package com.jbank.batch.interest;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.ErrorCode;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.GlAccount;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.service.LedgerPosting;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 계약 하나당 원금·이자 입금(거래와 원장 각 한 건)과 계약 만기 전환을 한 청크 트랜잭션 안에서 처리한다. 하나라도 실패하면 모두 되돌아간다. 거래의 멱등키 유니크 제약이
 * 같은 계약의 원금·이자가 두 번 지급되는 것을 막는다.
 */
@Component
public class MaturedContractInterestItemWriter implements ItemWriter<MaturedContractInterest> {

  private static final Logger log =
      LoggerFactory.getLogger(MaturedContractInterestItemWriter.class);

  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerPosting ledgerPosting;
  private final ProductContractRepository productContractRepository;
  private final ApplicationEventPublisher eventPublisher;

  public MaturedContractInterestItemWriter(
      AccountRepository accountRepository,
      TransactionRepository transactionRepository,
      LedgerPosting ledgerPosting,
      ProductContractRepository productContractRepository,
      ApplicationEventPublisher eventPublisher) {
    this.accountRepository = accountRepository;
    this.transactionRepository = transactionRepository;
    this.ledgerPosting = ledgerPosting;
    this.productContractRepository = productContractRepository;
    this.eventPublisher = eventPublisher;
  }

  @Override
  public void write(Chunk<? extends MaturedContractInterest> chunk) {
    for (MaturedContractInterest item : chunk) {
      payMaturity(item.contract(), item.interestAmount());
    }
  }

  private void payMaturity(ProductContract contract, BigDecimal interestAmount) {
    Account account =
        accountRepository
            .findByIdForUpdate(contract.getAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));

    // 상태는 반드시 잠근 뒤에 본다. 가입 상품이 있으면 해지가 거절되지만, 그 규칙이 생기기 전에 해지된 계좌가
    // 있을 수 있다. 해지 계좌에 입금하면 고객이 찾을 수 없는 돈이 되므로 계약을 그대로 두고 매 실행마다 알린다.
    if (account.getStatus() == AccountStatus.CLOSED) {
      log.warn(
          "만기 지급 보류: 가입 계좌가 해지되어 운영자 확인이 필요합니다. contractId={}, accountId={}",
          contract.getContractId(),
          account.getAccountId());
      return;
    }

    credit(
        account,
        TransactionType.MATURITY_PRINCIPAL,
        contract.getSubscriptionAmount(),
        "PRINCIPAL-" + contract.getContractId(),
        "만기 원금 지급(계약 " + contract.getContractId() + ")");
    // 원 단위로 절사하면 이자가 0원일 수 있다. 0원 거래는 DB 제약(amount > 0)에 걸려 원금까지 막는다.
    if (interestAmount.signum() > 0) {
      credit(
          account,
          TransactionType.INTEREST,
          interestAmount,
          "INTEREST-" + contract.getContractId(),
          "만기 이자 지급(계약 " + contract.getContractId() + ")");
    }

    contract.markMatured();
    productContractRepository.save(contract);
  }

  private void credit(
      Account account,
      TransactionType transactionType,
      BigDecimal amount,
      String idempotencyKey,
      String memo) {
    Transaction transaction =
        transactionRepository.save(
            new Transaction(
                transactionType, null, account.getAccountId(), amount, idempotencyKey, memo));

    OffsetDateTime occurredAt = OffsetDateTime.now();
    account.credit(amount);
    ledgerPosting.post(
        new LedgerEntry(
            account.getAccountId(),
            transaction.getTransactionId(),
            EntryType.CREDIT,
            amount,
            account.getCurrentBalanceCache(),
            occurredAt),
        transactionType == TransactionType.INTEREST
            ? GlAccount.INTEREST_EXPENSE
            : GlAccount.TIME_DEPOSIT);
    transaction.complete(occurredAt);
    eventPublisher.publishEvent(
        AuditEvent.bySystem(
            transactionType == TransactionType.INTEREST
                ? "INTEREST_PAID"
                : "MATURITY_PRINCIPAL_PAID",
            "TRANSACTION",
            transaction.getTransactionId(),
            Map.of(
                "accountId", String.valueOf(account.getAccountId()),
                "amount", amount.toPlainString())));
  }
}
