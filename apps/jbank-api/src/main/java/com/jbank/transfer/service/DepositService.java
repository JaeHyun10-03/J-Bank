package com.jbank.transfer.service;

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
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.AccountTransactionResponse;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositService {

  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerPosting ledgerPosting;
  private final IdempotencyRecovery idempotencyRecovery;
  private final ApplicationEventPublisher eventPublisher;

  public DepositService(
      AccountRepository accountRepository,
      TransactionRepository transactionRepository,
      LedgerPosting ledgerPosting,
      IdempotencyRecovery idempotencyRecovery,
      ApplicationEventPublisher eventPublisher) {
    this.accountRepository = accountRepository;
    this.transactionRepository = transactionRepository;
    this.ledgerPosting = ledgerPosting;
    this.idempotencyRecovery = idempotencyRecovery;
    this.eventPublisher = eventPublisher;
  }

  @Transactional
  public AccountTransactionResponse deposit(
      Long accountId, BigDecimal amount, String idempotencyKey, Long requestingCustomerId) {
    Transaction existing = transactionRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
    if (existing != null) {
      return toResponse(existing, resolveBalanceAfter(existing, requestingCustomerId));
    }

    Account account =
        accountRepository
            .findByIdForUpdate(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }

    OffsetDateTime occurredAt = OffsetDateTime.now();
    Transaction transaction =
        new Transaction(
            TransactionType.DEPOSIT, null, account.getAccountId(), amount, idempotencyKey, null);
    // 완료한 상태로 한 번에 넣는다. 진행 중으로 넣고 고쳐도 커밋 전이라 밖에서는 보이지 않고 쓰기만 한 번 는다.
    transaction.complete(occurredAt);
    try {
      transaction = transactionRepository.save(transaction);
    } catch (DataIntegrityViolationException e) {
      return idempotencyRecovery.recoverInNewTransaction(
          () -> {
            Transaction raced =
                transactionRepository.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> e);
            return toResponse(raced, resolveBalanceAfter(raced, requestingCustomerId));
          });
    }

    account.credit(amount);
    ledgerPosting.post(
        new LedgerEntry(
            account.getAccountId(),
            transaction.getTransactionId(),
            EntryType.CREDIT,
            amount,
            account.getCurrentBalanceCache(),
            occurredAt),
        GlAccount.CASH);
    eventPublisher.publishEvent(
        AuditEvent.byCustomer(
            account.getCustomerId(),
            "DEPOSIT_COMPLETED",
            "TRANSACTION",
            transaction.getTransactionId(),
            Map.of(
                "accountId", String.valueOf(account.getAccountId()),
                "amount", amount.toPlainString())));

    return toResponse(transaction, account.getCurrentBalanceCache());
  }

  private BigDecimal resolveBalanceAfter(Transaction transaction, Long requestingCustomerId) {
    Account account =
        accountRepository
            .findById(transaction.getToAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    return account.getCurrentBalanceCache();
  }

  private AccountTransactionResponse toResponse(Transaction transaction, BigDecimal balanceAfter) {
    return new AccountTransactionResponse(
        String.valueOf(transaction.getTransactionId()),
        String.valueOf(transaction.getToAccountId()),
        transaction.getTransactionType(),
        transaction.getAmount(),
        balanceAfter,
        transaction.getProcessedAt());
  }
}
