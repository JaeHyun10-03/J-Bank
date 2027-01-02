package com.jbank.transfer.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.repository.AccountRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.repository.LedgerEntryRepository;
import com.jbank.transfer.domain.PendingCredit;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.TransactionDirection;
import com.jbank.transfer.dto.TransactionHistoryFilter;
import com.jbank.transfer.dto.TransactionSummaryResponse;
import com.jbank.transfer.repository.AccountHolder;
import com.jbank.transfer.repository.TransactionRepository;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransactionHistoryService {

  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;

  public TransactionHistoryService(
      AccountRepository accountRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository) {
    this.accountRepository = accountRepository;
    this.transactionRepository = transactionRepository;
    this.ledgerEntryRepository = ledgerEntryRepository;
  }

  @Transactional(readOnly = true)
  public PageResponse<TransactionSummaryResponse> getHistory(
      Long accountId,
      TransactionHistoryFilter filter,
      OffsetDateTime from,
      OffsetDateTime to,
      Pageable pageable,
      Long requestingCustomerId) {
    Account account =
        accountRepository
            .findById(accountId)
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }

    Page<Transaction> page =
        transactionRepository.findAll(
            buildSpecification(accountId, filter, from, to),
            StablePageable.newestFirst(pageable, "transactionId"));
    Map<Long, AccountHolder> counterparties = loadCounterparties(accountId, page.getContent());
    Map<Long, BigDecimal> balances = loadBalances(accountId, page.getContent());
    return PageResponse.from(
        page.map(transaction -> toSummary(accountId, transaction, counterparties, balances)));
  }

  // 거래마다 조회하면 건수만큼 SQL이 늘어난다. 한 페이지 분량을 한 번에 읽어 맞춘다.
  private Map<Long, AccountHolder> loadCounterparties(
      Long accountId, List<Transaction> transactions) {
    Set<Long> accountIds =
        transactions.stream()
            .filter(transaction -> transaction.getTransactionType() == TransactionType.TRANSFER)
            .map(transaction -> counterpartyId(accountId, transaction))
            .collect(Collectors.toSet());
    return transactionRepository.findHolders(accountIds).stream()
        .collect(Collectors.toMap(AccountHolder::accountId, Function.identity()));
  }

  private Map<Long, BigDecimal> loadBalances(Long accountId, List<Transaction> transactions) {
    List<Long> transactionIds = transactions.stream().map(Transaction::getTransactionId).toList();
    return ledgerEntryRepository
        .findByAccountIdAndTransactionIdIn(accountId, transactionIds)
        .stream()
        .collect(
            Collectors.toMap(LedgerEntry::getTransactionId, LedgerEntry::getBalanceAfterSnapshot));
  }

  private Specification<Transaction> buildSpecification(
      Long accountId, TransactionHistoryFilter filter, OffsetDateTime from, OffsetDateTime to) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      // 인증 대기와 취소도 거래 행으로 남는다. 받는 쪽에 보이면 오지 않은 돈과 보낸 사람의 이름·계좌번호가 드러난다.
      predicates.add(
          cb.or(
              cb.equal(root.get("fromAccountId"), accountId),
              cb.and(
                  cb.equal(root.get("toAccountId"), accountId),
                  cb.equal(root.get("status"), TransactionStatus.COMPLETED))));

      if (filter != null) {
        switch (filter) {
          case DEPOSIT ->
              predicates.add(cb.equal(root.get("transactionType"), TransactionType.DEPOSIT));
          case WITHDRAWAL ->
              // 고객에게는 둘 다 계좌에서 나간 돈이다. 가입을 출금으로 적던 때처럼 함께 보여준다.
              predicates.add(
                  root.get("transactionType")
                      .in(TransactionType.WITHDRAWAL, TransactionType.SUBSCRIPTION));
          case TRANSFER_IN -> {
            predicates.add(cb.equal(root.get("transactionType"), TransactionType.TRANSFER));
            predicates.add(cb.equal(root.get("toAccountId"), accountId));
          }
          case TRANSFER_OUT -> {
            predicates.add(cb.equal(root.get("transactionType"), TransactionType.TRANSFER));
            predicates.add(cb.equal(root.get("fromAccountId"), accountId));
          }
        }
      }
      // 이체 입금은 수신 계좌에 비동기로 반영된다(ADR 0012). 반영 전에는 받는 사람의 잔액에도 내역에도
      // 보이지 않게, 이 계좌가 받을 미반영 입금 대기가 있는 거래는 뺀다. 반영 뒤에는 원래 거래 시각 위치에 나타난다.
      Subquery<Long> unapplied = query.subquery(Long.class);
      Root<PendingCredit> credit = unapplied.from(PendingCredit.class);
      unapplied
          .select(credit.get("pendingCreditId"))
          .where(
              cb.equal(credit.get("transactionId"), root.get("transactionId")),
              cb.equal(credit.get("accountId"), accountId),
              cb.isNull(credit.get("appliedAt")));
      predicates.add(cb.not(cb.exists(unapplied)));

      if (from != null) {
        predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), from));
      }
      if (to != null) {
        predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), to));
      }
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static boolean isOutgoing(Long accountId, Transaction transaction) {
    return accountId.equals(transaction.getFromAccountId());
  }

  private static Long counterpartyId(Long accountId, Transaction transaction) {
    return isOutgoing(accountId, transaction)
        ? transaction.getToAccountId()
        : transaction.getFromAccountId();
  }

  private static TransactionSummaryResponse toSummary(
      Long accountId,
      Transaction transaction,
      Map<Long, AccountHolder> counterparties,
      Map<Long, BigDecimal> balances) {
    AccountHolder counterparty =
        transaction.getTransactionType() == TransactionType.TRANSFER
            ? counterparties.get(counterpartyId(accountId, transaction))
            : null;
    return new TransactionSummaryResponse(
        String.valueOf(transaction.getTransactionId()),
        transaction.getTransactionType(),
        transaction.getAmount(),
        transaction.getStatus(),
        transaction.getMemo(),
        transaction.getProcessedAt(),
        transaction.getCreatedAt(),
        isOutgoing(accountId, transaction) ? TransactionDirection.OUT : TransactionDirection.IN,
        counterparty == null ? null : counterparty.recipientName(),
        counterparty == null ? null : counterparty.accountNumber(),
        balances.get(transaction.getTransactionId()));
  }
}
