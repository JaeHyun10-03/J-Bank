package com.jbank.scheduled.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import com.jbank.scheduled.domain.RunStatus;
import com.jbank.scheduled.domain.ScheduledTransfer;
import com.jbank.scheduled.domain.ScheduledTransferDates;
import com.jbank.scheduled.domain.ScheduledTransferException;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import com.jbank.scheduled.dto.ScheduledTransferRequest;
import com.jbank.scheduled.dto.ScheduledTransferResponse;
import com.jbank.scheduled.dto.ScheduledTransferRunResponse;
import com.jbank.scheduled.repository.ScheduledTransferRepository;
import com.jbank.scheduled.repository.ScheduledTransferRunRepository;
import com.jbank.transfer.domain.TransactionException;
import com.jbank.transfer.repository.AccountHolder;
import com.jbank.transfer.repository.TransactionRepository;
import com.jbank.transfer.service.RecipientLookupLimit;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 예약·자동이체의 등록·인증·조회·취소. 실행은 하지 않는다. 락 순서는 고객 → 예약이체 → 계좌다. */
@Service
public class ScheduledTransferService {

  private static final int MAX_IN_PROGRESS = 20;

  private final ScheduledTransferRepository scheduledTransferRepository;
  private final ScheduledTransferRunRepository runRepository;
  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final RecipientLookupLimit lookupLimit;
  private final ScheduledTransferOtp otp;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;
  private final BigDecimal otpThresholdAmount;

  public ScheduledTransferService(
      ScheduledTransferRepository scheduledTransferRepository,
      ScheduledTransferRunRepository runRepository,
      AccountRepository accountRepository,
      TransactionRepository transactionRepository,
      RecipientLookupLimit lookupLimit,
      ScheduledTransferOtp otp,
      PlatformTransactionManager transactionManager,
      Clock clock,
      @Value("${jbank.transfer.otp.threshold-amount:10000000}") BigDecimal otpThresholdAmount) {
    this.scheduledTransferRepository = scheduledTransferRepository;
    this.runRepository = runRepository;
    this.accountRepository = accountRepository;
    this.transactionRepository = transactionRepository;
    this.lookupLimit = lookupLimit;
    this.otp = otp;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
    this.clock = clock;
    this.otpThresholdAmount = otpThresholdAmount;
  }

  /** 등록한다. 잔액은 확인하지도 묶지도 않는다. 임계금액을 넘으면 인증 대기로 만든다. */
  public ScheduledTransferResponse register(
      ScheduledTransferRequest request, String idempotencyKey, Long customerId) {
    Optional<ScheduledTransfer> existing =
        scheduledTransferRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
    if (existing.isPresent()) {
      return toResponse(existing.get());
    }
    if (request.fromAccountNumber().equals(request.toAccountNumber())) {
      throw new TransactionException(ErrorCode.TXN_002_SAME_ACCOUNT_TRANSFER);
    }
    LocalDate firstDueDate =
        ScheduledTransferDates.firstDueDate(
            ScheduledTransferDates.today(clock.instant()),
            request.repeatType(),
            request.startDate(),
            request.dayOfMonth(),
            request.endDate());
    // 등록 결과로도 계좌가 있는지 알 수 있어 예금주 조회와 함께 센다. Redis를 부르는 동안 행을 잠그지 않게 먼저 한다.
    lookupLimit.acquire(customerId);

    return transactionTemplate.execute(
        status -> create(request, idempotencyKey, customerId, firstDueDate));
  }

  private ScheduledTransferResponse create(
      ScheduledTransferRequest request,
      String idempotencyKey,
      Long customerId,
      LocalDate firstDueDate) {
    lockCustomer(customerId);
    // 같은 키로 동시에 온 요청은 고객 행에서 줄을 선다. 기다린 쪽은 먼저 만들어진 예약을 그대로 돌려준다.
    Optional<ScheduledTransfer> raced =
        scheduledTransferRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
    if (raced.isPresent()) {
      return toResponse(raced.get());
    }

    Account from;
    Account to;
    if (request.fromAccountNumber().compareTo(request.toAccountNumber()) < 0) {
      from = lockSender(request.fromAccountNumber());
      to = lockReceiver(request.toAccountNumber());
    } else {
      to = lockReceiver(request.toAccountNumber());
      from = lockSender(request.fromAccountNumber());
    }
    if (!from.getCustomerId().equals(customerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    requireActive(from);
    if (to.getStatus() != AccountStatus.ACTIVE) {
      throw new TransactionException(ErrorCode.TXN_004_COUNTERPARTY_ACCOUNT_INVALID);
    }

    // 락을 기다린 시간만큼 지난 뒤의 시각이어야 만료된 인증 대기를 바르게 뺀다.
    Instant now = clock.instant();
    if (scheduledTransferRepository.countInProgress(customerId, now) >= MAX_IN_PROGRESS) {
      throw new ScheduledTransferException(ErrorCode.SCH_001_LIMIT_EXCEEDED);
    }
    boolean needsOtp = request.amount().compareTo(otpThresholdAmount) > 0;
    ScheduledTransfer saved =
        scheduledTransferRepository.save(
            new ScheduledTransfer(
                customerId,
                from.getAccountId(),
                to.getAccountId(),
                request.amount(),
                request.memo(),
                request.repeatType(),
                request.dayOfMonth(),
                request.startDate(),
                request.endDate(),
                firstDueDate,
                needsOtp ? now.plus(otp.expiry()) : null,
                idempotencyKey,
                now));
    ScheduledTransferResponse response = toResponse(saved);
    if (!needsOtp) {
      return response;
    }
    // 번호를 저장하지 못하면 인증할 수 없는 예약이 남지 않게 등록도 되돌린다.
    return otp.issue(saved.getScheduledTransferId())
        .map(response::withDemoOtpCode)
        .orElse(response);
  }

  /** 고액 예약의 인증번호를 확인하고 시작한다. 번호 비교와 상태 변경은 서로 다른 저장소라 상태를 앞뒤로 두 번 확인한다. */
  public ScheduledTransferResponse verifyOtp(Long id, String otpCode, Long customerId) {
    findOwned(id, customerId).requireOtpPending(clock.instant());

    return switch (otp.verify(id, otpCode)) {
      case MATCH -> transactionTemplate.execute(status -> activate(id, customerId));
      case MISMATCH -> throw new ScheduledTransferException(ErrorCode.AUTH_004_OTP_MISMATCH);
      case LIMIT_EXCEEDED -> {
        transactionTemplate.executeWithoutResult(
            status -> lockOwned(id, customerId).cancel(clock.instant()));
        throw new ScheduledTransferException(ErrorCode.AUTH_004_OTP_MISMATCH);
      }
      case ALREADY_USED ->
          throw new ScheduledTransferException(ErrorCode.TXN_005_TRANSACTION_NOT_PENDING);
      case EXPIRED -> throw new ScheduledTransferException(ErrorCode.AUTH_005_OTP_EXPIRED);
    };
  }

  private ScheduledTransferResponse activate(Long id, Long customerId) {
    lockCustomer(customerId);
    ScheduledTransfer scheduledTransfer = lockOwned(id, customerId);
    Account from =
        accountRepository
            .lockForBalanceUpdate(scheduledTransfer.getFromAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    scheduledTransfer.requireOtpPending(clock.instant());
    requireActive(from);
    scheduledTransfer.confirmOtp(clock.instant());
    return toResponse(scheduledTransfer);
  }

  /** 앞으로의 회차를 멈춘다. 실행 중이면 끝나기를 기다린 뒤 판단하므로 이미 빠져나간 회차는 완료로 남는다. */
  @Transactional
  public ScheduledTransferResponse cancel(Long id, Long customerId) {
    ScheduledTransfer scheduledTransfer = lockOwned(id, customerId);
    scheduledTransfer.cancel(clock.instant());
    runRepository
        .findByScheduledTransferIdAndStatus(id, RunStatus.RETRYING)
        .ifPresent(ScheduledTransferRun::cancel);
    return toResponse(scheduledTransfer);
  }

  @Transactional(readOnly = true)
  public ScheduledTransferResponse get(Long id, Long customerId) {
    return toResponse(findOwned(id, customerId));
  }

  @Transactional(readOnly = true)
  public PageResponse<ScheduledTransferResponse> list(Long customerId, Pageable pageable) {
    Page<ScheduledTransfer> page =
        scheduledTransferRepository.findVisible(
            customerId,
            clock.instant(),
            StablePageable.newestFirst(pageable, "scheduledTransferId"));
    Function<ScheduledTransfer, ScheduledTransferResponse> mapper = mapper(page.getContent());
    return PageResponse.from(page.map(mapper));
  }

  @Transactional(readOnly = true)
  public PageResponse<ScheduledTransferRunResponse> listRuns(
      Long id, Long customerId, Pageable pageable) {
    findOwned(id, customerId);
    return PageResponse.from(
        runRepository
            .findByScheduledTransferId(id, StablePageable.newestFirst(pageable, "dueDate"))
            .map(ScheduledTransferRunResponse::from));
  }

  // 남의 예약은 있는지도 알려주지 않으려고 없는 것과 같게 답한다.
  private ScheduledTransfer findOwned(Long id, Long customerId) {
    return scheduledTransferRepository
        .findByScheduledTransferIdAndCustomerId(id, customerId)
        .orElseThrow(() -> new ScheduledTransferException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private ScheduledTransfer lockOwned(Long id, Long customerId) {
    return scheduledTransferRepository
        .lockOwned(id, customerId)
        .orElseThrow(() -> new ScheduledTransferException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private void lockCustomer(Long customerId) {
    scheduledTransferRepository
        .lockCustomer(customerId)
        .orElseThrow(() -> new ScheduledTransferException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private Account lockSender(String accountNumber) {
    return accountRepository
        .lockSenderByAccountNumber(accountNumber)
        .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private Account lockReceiver(String accountNumber) {
    return accountRepository
        .lockReceiverByAccountNumber(accountNumber)
        .orElseThrow(
            () -> new TransactionException(ErrorCode.TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND));
  }

  private static void requireActive(Account account) {
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }
  }

  private ScheduledTransferResponse toResponse(ScheduledTransfer scheduledTransfer) {
    return mapper(List.of(scheduledTransfer)).apply(scheduledTransfer);
  }

  /** 계좌·예금주·마지막 결과를 한 번에 읽어, 목록이 길어져도 SQL 수가 늘지 않게 한다. */
  private Function<ScheduledTransfer, ScheduledTransferResponse> mapper(
      List<ScheduledTransfer> scheduledTransfers) {
    Set<Long> accountIds = new HashSet<>();
    scheduledTransfers.forEach(
        s -> {
          accountIds.add(s.getFromAccountId());
          accountIds.add(s.getToAccountId());
        });
    Map<Long, AccountHolder> holders =
        transactionRepository.findHolders(accountIds).stream()
            .collect(Collectors.toMap(AccountHolder::accountId, Function.identity()));
    Map<Long, ScheduledTransferRun> lastRuns =
        scheduledTransfers.isEmpty()
            ? Map.of()
            : runRepository
                .findLatest(
                    scheduledTransfers.stream()
                        .map(ScheduledTransfer::getScheduledTransferId)
                        .toList())
                .stream()
                .collect(
                    Collectors.toMap(
                        ScheduledTransferRun::getScheduledTransferId, Function.identity()));
    return s -> {
      AccountHolder to = holders.get(s.getToAccountId());
      ScheduledTransferRun lastRun = lastRuns.get(s.getScheduledTransferId());
      return new ScheduledTransferResponse(
          String.valueOf(s.getScheduledTransferId()),
          s.getStatus(),
          s.getRepeatType(),
          s.getDayOfMonth(),
          s.getStartDate(),
          s.getEndDate(),
          s.getNextDueDate(),
          s.getNextRunAt(),
          s.getAmount(),
          s.getMemo(),
          holders.get(s.getFromAccountId()).accountNumber(),
          to.accountNumber(),
          to.recipientName(),
          s.getOtpExpiresAt(),
          lastRun == null ? null : ScheduledTransferRunResponse.from(lastRun),
          null);
    };
  }
}
