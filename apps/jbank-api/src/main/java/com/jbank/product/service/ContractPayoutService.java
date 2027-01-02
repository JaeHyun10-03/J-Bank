package com.jbank.product.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.BankDay;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.ErrorCode;
import com.jbank.product.domain.ContractPayout;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.ContractTerms;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.PayoutType;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.domain.ProductException;
import com.jbank.product.dto.ContractPayoutResponse;
import com.jbank.product.dto.TerminationQuoteResponse;
import com.jbank.product.repository.ContractPayoutRepository;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.transfer.service.IdempotencyRecovery;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 고객이 요청하는 계약의 지급. 만기 배치와 같은 계약을 동시에 다룰 수 있어 잠그는 순서를 계좌, 계약으로 맞춘다. */
@Service
public class ContractPayoutService {

  private final ProductContractRepository contractRepository;
  private final ContractPayoutRepository payoutRepository;
  private final AccountRepository accountRepository;
  private final ContractTermsReader termsReader;
  private final ContractPayer contractPayer;
  private final IdempotencyRecovery idempotencyRecovery;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  public ContractPayoutService(
      ProductContractRepository contractRepository,
      ContractPayoutRepository payoutRepository,
      AccountRepository accountRepository,
      ContractTermsReader termsReader,
      ContractPayer contractPayer,
      IdempotencyRecovery idempotencyRecovery,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this.contractRepository = contractRepository;
    this.payoutRepository = payoutRepository;
    this.accountRepository = accountRepository;
    this.termsReader = termsReader;
    this.contractPayer = contractPayer;
    this.idempotencyRecovery = idempotencyRecovery;
    this.eventPublisher = eventPublisher;
    this.clock = clock;
  }

  /** 지금 해지하면 받을 금액. 해지할 수 없는 계약이면 해지할 때와 같은 이유로 거절한다. */
  @Transactional(readOnly = true)
  public TerminationQuoteResponse quoteTermination(Long contractId, Long requestingCustomerId) {
    ProductContract contract = findOwn(contractId, requestingCustomerId);
    Account account =
        accountRepository
            .findById(contract.getAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    LocalDate today = BankDay.of(clock.instant());
    requireTerminable(contract, account, today);

    ContractTerms terms = termsReader.termsOf(contract);
    DepositInterest interest = DepositInterest.atTermination(contract, terms, today);
    BigDecimal principal = contract.getSubscriptionAmount();
    return new TerminationQuoteResponse(
        String.valueOf(contractId),
        interest.heldDays(),
        interest.appliedRate(),
        principal,
        interest.gross(),
        interest.incomeTax(),
        interest.localIncomeTax(),
        principal.add(interest.net()),
        account.getAccountNumber(),
        principal.add(DepositInterest.atMaturity(contract, terms).net()));
  }

  /**
   * 만기 전에 해지하고 원금과 세후 이자를 가입 계좌에 넣는다. 같은 키와 같은 내용으로 다시 보내면 처음 결과를 돌려준다.
   *
   * @param expectedTotal 고객이 화면에서 본 받을 총액. 자정을 넘기는 등으로 지금 계산과 다르면 아무것도 바꾸지 않는다.
   */
  @Transactional
  public ContractPayoutResponse terminate(
      Long contractId, BigDecimal expectedTotal, String idempotencyKey, Long requestingCustomerId) {
    Supplier<Optional<ContractPayoutResponse>> firstResult =
        () ->
            payoutRepository
                .findByIdempotencyKey(idempotencyKey)
                .map(
                    payout -> {
                      requireSameOwner(payout, requestingCustomerId);
                      requireSameRequest(
                          payout.getPayoutType() == PayoutType.EARLY_TERMINATION
                              && payout.getContractId().equals(contractId)
                              && payout.getTotal().compareTo(expectedTotal) == 0);
                      return replay(payout);
                    });
    Optional<ContractPayoutResponse> replayed = firstResult.get();
    if (replayed.isPresent()) {
      return replayed.get();
    }

    ProductContract contract = findOwn(contractId, requestingCustomerId);
    Account account =
        accountRepository
            .findByIdForUpdate(contract.getAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    // 잠금을 기다리는 동안 같은 키의 해지가 끝났을 수 있다.
    replayed = firstResult.get();
    if (replayed.isPresent()) {
      return replayed.get();
    }

    // 잠금을 기다리다 자정을 넘길 수 있어 시각은 잠근 뒤에 정한다.
    OffsetDateTime now = now();
    LocalDate today = BankDay.of(now.toInstant());
    requireTerminable(contract, account, today);
    DepositInterest interest =
        DepositInterest.atTermination(contract, termsReader.termsOf(contract), today);
    if (contract.getSubscriptionAmount().add(interest.net()).compareTo(expectedTotal) != 0) {
      throw new ProductException(ErrorCode.PRD_006_PAYOUT_AMOUNT_CHANGED);
    }
    if (contractRepository.finishIfActive(contractId, ContractStatus.TERMINATED) == 0) {
      throw new ProductException(ErrorCode.PRD_003_CONTRACT_ENDED);
    }

    try {
      ContractPayout payout =
          contractPayer.pay(
              contract, PayoutType.EARLY_TERMINATION, account, interest, now, idempotencyKey);
      audit("CONTRACT_TERMINATED", payout, requestingCustomerId);
      return ContractPayoutResponse.of(payout, account.getAccountNumber());
    } catch (DataIntegrityViolationException e) {
      // 다른 계좌의 계약에 같은 키를 동시에 보내면 서로 기다리지 않아 여기까지 온다.
      return idempotencyRecovery.recoverInNewTransaction(
          () -> firstResult.get().orElseThrow(() -> e));
    }
  }

  /** DB에서 읽은 시각과 같은 모양(UTC, 마이크로초)이다. 그래야 다시 보낸 요청의 답이 처음과 같다. */
  private OffsetDateTime now() {
    return clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
  }

  /** 없는 계약과 남의 계약은 똑같이 답한다. 다르게 답하면 계약번호가 있는지 알 수 있다. */
  private ProductContract findOwn(Long contractId, Long requestingCustomerId) {
    return contractRepository
        .findById(contractId)
        .filter(contract -> contract.getCustomerId().equals(requestingCustomerId))
        .orElseThrow(() -> new ProductException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private void requireTerminable(ProductContract contract, Account account, LocalDate today) {
    if (contractRepository.findStatus(contract.getContractId()) != ContractStatus.ACTIVE) {
      throw new ProductException(ErrorCode.PRD_003_CONTRACT_ENDED);
    }
    requireSubscriptionPaid(contract);
    if (isMatured(contract, today)) {
      throw new ProductException(ErrorCode.PRD_004_CONTRACT_MATURED);
    }
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }
  }

  /** 가입금이 계좌에서 빠지지 않은 계약은 모든 지급을 보류한다. 지급하면 은행이 없던 돈을 주게 된다. */
  private void requireSubscriptionPaid(ProductContract contract) {
    if (contractRepository.findPaidIn(List.of(contract.getContractId())).isEmpty()) {
      throw new ProductException(ErrorCode.PRD_005_PAYOUT_ON_HOLD);
    }
  }

  /** 만기 배치와 같은 기준이다. 시각이 아니라 한국 시각의 날짜로 본다. */
  private static boolean isMatured(ProductContract contract, LocalDate today) {
    return !today.isBefore(BankDay.of(contract.getMaturityAt().toInstant()));
  }

  private void requireSameOwner(ContractPayout payout, Long requestingCustomerId) {
    boolean own =
        contractRepository
            .findById(payout.getContractId())
            .filter(contract -> contract.getCustomerId().equals(requestingCustomerId))
            .isPresent();
    if (!own) {
      throw new ProductException(ErrorCode.COMMON_003_FORBIDDEN);
    }
  }

  private static void requireSameRequest(boolean same) {
    if (!same) {
      throw new ProductException(
          ErrorCode.COMMON_005_CONFLICT, "이미 처리한 요청과 내용이 다릅니다. 내 가입상품을 확인한 뒤 다시 시도해주세요");
    }
  }

  private ContractPayoutResponse replay(ContractPayout payout) {
    return ContractPayoutResponse.of(
        payout,
        accountRepository
            .findById(payout.getAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND))
            .getAccountNumber());
  }

  private void audit(String eventType, ContractPayout payout, Long customerId) {
    eventPublisher.publishEvent(
        AuditEvent.byCustomer(
            customerId,
            eventType,
            "PRODUCT_CONTRACT",
            payout.getContractId(),
            Map.of(
                "accountId", String.valueOf(payout.getAccountId()),
                "principal", payout.getPrincipal().toPlainString(),
                "amount", payout.getTotal().toPlainString())));
  }
}
