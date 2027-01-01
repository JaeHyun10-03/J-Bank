package com.jbank.account.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountNumberGenerator;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.dto.AccountCloseResponse;
import com.jbank.account.dto.AccountDetailResponse;
import com.jbank.account.dto.AccountOpenRequest;
import com.jbank.account.dto.AccountOpenResponse;
import com.jbank.account.dto.AccountStatusChangeRequest;
import com.jbank.account.dto.AccountStatusChangeResponse;
import com.jbank.account.dto.BalanceResponse;
import com.jbank.account.dto.CustomerAccountSummaryResponse;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.event.AccountStatusChangedEvent;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.customer.repository.CustomerRiskAssessmentHistoryRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

  private static final String ACTOR_OPERATOR = "OPERATOR";
  private static final String ACTOR_CUSTOMER = "CUSTOMER";

  private final AccountRepository accountRepository;
  private final CustomerRepository customerRepository;
  private final CustomerRiskAssessmentHistoryRepository historyRepository;
  private final AccountNumberGenerator accountNumberGenerator;
  private final PendingReleaseCloser pendingReleaseCloser;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  public AccountService(
      AccountRepository accountRepository,
      CustomerRepository customerRepository,
      CustomerRiskAssessmentHistoryRepository historyRepository,
      AccountNumberGenerator accountNumberGenerator,
      PendingReleaseCloser pendingReleaseCloser,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this.accountRepository = accountRepository;
    this.customerRepository = customerRepository;
    this.historyRepository = historyRepository;
    this.accountNumberGenerator = accountNumberGenerator;
    this.pendingReleaseCloser = pendingReleaseCloser;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
  }

  @Transactional
  public AccountOpenResponse open(AccountOpenRequest request, Long customerId) {
    Customer customer =
        customerRepository
            .findById(customerId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));

    if (customer.getStatus() != CustomerStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_006_CUSTOMER_STATUS_INVALID);
    }
    // ponytail: EDD 완료 여부를 별도 컬럼으로 추적하지 않고, 최초 SYSTEM 판정 이후 이력이
    // 추가로 쌓였는지로 대신 판단한다. eddCompletedAt 컬럼이 생기면 이 조건을 대체한다.
    if (customer.getKycGrade() == KycGrade.EDD
        && historyRepository.findByCustomerId(customerId).size() <= 1) {
      throw new AccountException(ErrorCode.ACC_005_CDD_NOT_COMPLETED);
    }
    if (request.initialDeposit().compareTo(BigDecimal.ZERO) != 0) {
      throw new AccountException(ErrorCode.COMMON_001_VALIDATION_FAILED, "W1에서는 초기 입금 0원만 지원합니다");
    }

    String accountNumber = accountNumberGenerator.generate();
    OffsetDateTime openedAt = OffsetDateTime.now();
    Account account =
        new Account(
            accountNumber,
            customerId,
            request.productType(),
            AccountStatus.ACTIVE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            openedAt);
    Long accountId = accountRepository.save(account).getAccountId();

    return new AccountOpenResponse(
        String.valueOf(accountId), accountNumber, AccountStatus.ACTIVE, openedAt);
  }

  // ponytail: 인증 필터체인이 아직 없어(W3 예정) 소유자 확인용 customerId를 파라미터로
  // 직접 받는다. W3에서 세션에서 추출한 값으로 교체한다.
  @Transactional(readOnly = true)
  public AccountDetailResponse getDetail(Long accountId, Long requestingCustomerId) {
    Account account =
        accountRepository
            .findById(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    return new AccountDetailResponse(
        String.valueOf(account.getAccountId()),
        account.getAccountNumber(),
        String.valueOf(account.getCustomerId()),
        account.getAccountType(),
        account.getStatus(),
        account.getOpenedAt(),
        account.getClosedAt());
  }

  @Transactional
  public AccountStatusChangeResponse changeStatus(
      Long accountId, AccountStatusChangeRequest request, Long operatorId) {
    Account account =
        accountRepository
            .lockForStatusChange(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));

    AccountStatus previousStatus = account.getStatus();
    if (request.targetStatus() == AccountStatus.ACTIVE
        && (previousStatus == AccountStatus.SUSPENDED || previousStatus == AccountStatus.DORMANT)) {
      throw new AccountException(ErrorCode.ACC_015_RELEASE_APPROVAL_REQUIRED);
    }
    if (!isTransitionAllowed(previousStatus, request.targetStatus())) {
      throw new AccountException(ErrorCode.ACC_007_INVALID_STATUS_TRANSITION);
    }
    account.changeStatus(request.targetStatus());
    pendingReleaseCloser.closeByAccountChange(accountId);
    eventPublisher.publishEvent(
        new AccountStatusChangedEvent(
            accountId,
            previousStatus.name(),
            request.targetStatus().name(),
            ACTOR_OPERATOR,
            String.valueOf(operatorId),
            Map.of("reason", request.reason().strip()),
            OffsetDateTime.now()));

    return new AccountStatusChangeResponse(
        String.valueOf(accountId), previousStatus, request.targetStatus());
  }

  // ponytail: 인증이 없어(W3 예정) 소유자 확인용 customerId를 파라미터로 직접 받는다.
  @Transactional
  public AccountCloseResponse close(Long accountId, Long requestingCustomerId) {
    Account account =
        accountRepository
            .lockForStatusChange(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    if (account.getStatus() == AccountStatus.CLOSED) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }
    // 만기 원금이 돌아올 계좌라 잔액보다 먼저 확인한다. 잔액을 다 비운 뒤에야 해지할 수 없다고 알리지 않는다.
    if (accountRepository.hasActiveContract(accountId)) {
      throw new AccountException(ErrorCode.ACC_013_ACTIVE_CONTRACT_EXISTS);
    }
    if (accountRepository.hasScheduledTransfer(accountId, OffsetDateTime.now(clock))) {
      throw new AccountException(ErrorCode.ACC_014_SCHEDULED_TRANSFER_EXISTS);
    }
    if (account.getCurrentBalanceCache().compareTo(BigDecimal.ZERO) != 0) {
      throw new AccountException(ErrorCode.ACC_008_BALANCE_NOT_ZERO);
    }
    if (account.getHoldAmount().compareTo(BigDecimal.ZERO) != 0) {
      throw new AccountException(ErrorCode.ACC_010_HOLD_AMOUNT_REMAINS);
    }
    // 보이는 잔액이 0이어도 반영을 기다리는 입금이나 인증 대기 중인 입금이 있으면 해지하지 않는다 — 해지 뒤
    // 도착한 입금은 반영할 곳이 없다. 계좌를 FOR UPDATE로 잡은 뒤라 이 확인과 새 입금 사이 순서가 정해진다.
    if (accountRepository.hasIncomingInProgress(accountId)) {
      throw new AccountException(ErrorCode.ACC_012_PENDING_CREDIT_EXISTS);
    }

    AccountStatus previousStatus = account.getStatus();
    account.close();
    pendingReleaseCloser.closeByAccountChange(accountId);
    eventPublisher.publishEvent(
        new AccountStatusChangedEvent(
            accountId,
            previousStatus.name(),
            account.getStatus().name(),
            ACTOR_CUSTOMER,
            String.valueOf(requestingCustomerId),
            Map.of(),
            OffsetDateTime.now()));
    return new AccountCloseResponse(
        String.valueOf(accountId), account.getStatus(), account.getClosedAt());
  }

  // 잔액의 진실은 원장 합산이고 이 값은 캐시일 뿐이다(FR-TXN-004). 정합성 검증은 W5 배치가 맡는다.
  @Transactional(readOnly = true)
  public BalanceResponse getBalance(Long accountId, Long requestingCustomerId) {
    Account account =
        accountRepository
            .findById(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    return new BalanceResponse(
        String.valueOf(account.getAccountId()),
        account.getCurrentBalanceCache(),
        account.getHoldAmount(),
        account.getAvailableBalance(),
        OffsetDateTime.now());
  }

  /**
   * @param statuses 이 중 하나에 해당하는 계좌만 조회한다. null이거나 비어 있으면 전체를 조회한다.
   */
  @Transactional(readOnly = true)
  public PageResponse<CustomerAccountSummaryResponse> listByCustomer(
      Long customerId, List<AccountStatus> statuses, Pageable pageable) {
    Pageable stablePageable = StablePageable.of(pageable, "accountId");
    Page<Account> page =
        statuses == null || statuses.isEmpty()
            ? accountRepository.findByCustomerId(customerId, stablePageable)
            : accountRepository.findByCustomerIdAndStatusIn(customerId, statuses, stablePageable);
    return PageResponse.from(page.map(AccountService::toSummary));
  }

  private static CustomerAccountSummaryResponse toSummary(Account account) {
    OffsetDateTime asOf = OffsetDateTime.now();
    BigDecimal availableBalance =
        account.getCurrentBalanceCache().subtract(account.getHoldAmount());
    return new CustomerAccountSummaryResponse(
        String.valueOf(account.getAccountId()),
        account.getAccountNumber(),
        String.valueOf(account.getCustomerId()),
        account.getAccountType(),
        account.getStatus(),
        account.getOpenedAt(),
        account.getClosedAt(),
        account.getCurrentBalanceCache(),
        account.getHoldAmount(),
        availableBalance,
        asOf);
  }

  // 해지(CLOSED)는 API-005 전용이라 이 경로로는 진입/이탈 모두 허용하지 않는다.
  // 정상으로 되돌리는 것은 다른 운영자의 승인이 필요해 여기서 허용하지 않는다(AdminAccountReleaseService).
  private static boolean isTransitionAllowed(AccountStatus from, AccountStatus to) {
    if (from == to || to == AccountStatus.CLOSED || from == AccountStatus.CLOSED) {
      return false;
    }
    return switch (from) {
      case ACTIVE -> to == AccountStatus.SUSPENDED || to == AccountStatus.DORMANT;
      case SUSPENDED -> to == AccountStatus.DORMANT;
      case DORMANT, CLOSED -> false;
    };
  }
}
