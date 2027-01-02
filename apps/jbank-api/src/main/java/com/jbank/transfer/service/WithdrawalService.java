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
import com.jbank.transfer.domain.TransactionException;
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
public class WithdrawalService {

  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerPosting ledgerPosting;
  private final IdempotencyRecovery idempotencyRecovery;
  private final ApplicationEventPublisher eventPublisher;

  public WithdrawalService(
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
  public AccountTransactionResponse withdraw(
      Long accountId, BigDecimal amount, String idempotencyKey, Long requestingCustomerId) {
    Transaction existing = transactionRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
    if (existing != null) {
      return toResponse(existing, resolveBalanceAfter(existing, requestingCustomerId));
    }

    Account account = lockWithdrawable(accountId, amount, requestingCustomerId);
    try {
      return execute(account, TransactionType.WITHDRAWAL, amount, idempotencyKey);
    } catch (DataIntegrityViolationException e) {
      return idempotencyRecovery.recoverInNewTransaction(
          () -> {
            Transaction raced =
                transactionRepository.findByIdempotencyKey(idempotencyKey).orElseThrow(() -> e);
            return toResponse(raced, resolveBalanceAfter(raced, requestingCustomerId));
          });
    }
  }

  private Account lockWithdrawable(Long accountId, BigDecimal amount, Long requestingCustomerId) {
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
    if (account.getAvailableBalance().compareTo(amount) < 0) {
      throw new TransactionException(ErrorCode.TXN_001_INSUFFICIENT_BALANCE);
    }

    return account;
  }

  private AccountTransactionResponse execute(
      Account account, TransactionType type, BigDecimal amount, String idempotencyKey) {
    OffsetDateTime occurredAt = OffsetDateTime.now();
    Transaction transaction =
        new Transaction(type, account.getAccountId(), null, amount, idempotencyKey, null);
    // 완료한 상태로 한 번에 넣는다. 진행 중으로 넣고 고쳐도 커밋 전이라 밖에서는 보이지 않고 쓰기만 한 번 는다.
    transaction.complete(occurredAt);
    transaction = transactionRepository.save(transaction);

    account.debit(amount);
    ledgerPosting.post(
        new LedgerEntry(
            account.getAccountId(),
            transaction.getTransactionId(),
            EntryType.DEBIT,
            amount,
            account.getCurrentBalanceCache(),
            occurredAt),
        type == TransactionType.SUBSCRIPTION ? GlAccount.TIME_DEPOSIT : GlAccount.CASH);
    eventPublisher.publishEvent(
        AuditEvent.byCustomer(
            account.getCustomerId(),
            "WITHDRAWAL_COMPLETED",
            "TRANSACTION",
            transaction.getTransactionId(),
            Map.of(
                "accountId", String.valueOf(account.getAccountId()),
                "amount", amount.toPlainString())));

    return toResponse(transaction, account.getCurrentBalanceCache());
  }

  /**
   * 상품 가입금을 계좌에서 뺀다. 가입 트랜잭션의 일부이므로 반드시 새로 빠져야 한다. 같은 키의 거래가 이미 있으면 그 결과를 돌려주지 않고 거절한다. 돌려주면 돈이 빠지지
   * 않은 채 호출한 업무만 완료된다. 예외가 나면 호출한 트랜잭션 전체가 되돌려진다.
   */
  @Transactional
  public AccountTransactionResponse withdrawForSubscription(
      Long accountId, BigDecimal amount, String systemKey, Long requestingCustomerId) {
    if (transactionRepository.findByIdempotencyKey(systemKey).isPresent()) {
      throw alreadyUsed();
    }
    Account account = lockWithdrawable(accountId, amount, requestingCustomerId);
    try {
      return execute(account, TransactionType.SUBSCRIPTION, amount, systemKey);
    } catch (DataIntegrityViolationException e) {
      // 확인한 뒤 같은 키가 먼저 커밋된 경우. 이 트랜잭션은 이미 포기 상태라 어차피 되돌려진다.
      throw alreadyUsed();
    }
  }

  private static TransactionException alreadyUsed() {
    return new TransactionException(
        ErrorCode.COMMON_005_CONFLICT, "이미 처리된 출금이 있어 완료하지 못했습니다. 다시 시도해주세요");
  }

  private BigDecimal resolveBalanceAfter(Transaction transaction, Long requestingCustomerId) {
    Account account =
        accountRepository
            .findById(transaction.getFromAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    return account.getCurrentBalanceCache();
  }

  private AccountTransactionResponse toResponse(Transaction transaction, BigDecimal balanceAfter) {
    return new AccountTransactionResponse(
        String.valueOf(transaction.getTransactionId()),
        String.valueOf(transaction.getFromAccountId()),
        transaction.getTransactionType(),
        transaction.getAmount(),
        balanceAfter,
        transaction.getProcessedAt());
  }
}
