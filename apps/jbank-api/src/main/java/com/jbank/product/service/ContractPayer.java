package com.jbank.product.service;

import com.jbank.account.domain.Account;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.GlAccount;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.service.LedgerPosting;
import com.jbank.product.domain.ContractPayout;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.PayoutType;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.repository.ContractPayoutRepository;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 계약의 원금과 세후 이자를 계좌에 넣고 거래·원장·은행 쪽 기록·지급 기록을 남긴다. 지급하는 길이 여럿이어도 분개와 기록은 한 곳에서만 만든다.
 *
 * <p>지급해도 되는 계약인지는 부르는 쪽이 확인한다. 부르기 전에 받을 계좌, 계약의 순서로 잠가야 한다.
 */
@Component
public class ContractPayer {

  private final TransactionRepository transactionRepository;
  private final LedgerPosting ledgerPosting;
  private final ContractPayoutRepository payoutRepository;

  public ContractPayer(
      TransactionRepository transactionRepository,
      LedgerPosting ledgerPosting,
      ContractPayoutRepository payoutRepository) {
    this.transactionRepository = transactionRepository;
    this.ledgerPosting = ledgerPosting;
    this.payoutRepository = payoutRepository;
  }

  /**
   * @param interest 함께 줄 이자. 이자를 예전에 지급하고 원금만 남은 계약이면 null이다.
   * @param idempotencyKey 고객이 요청한 지급의 키. 배치이면 null이다.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public ContractPayout pay(
      ProductContract contract,
      PayoutType payoutType,
      Account account,
      DepositInterest interest,
      OffsetDateTime paidAt,
      String idempotencyKey) {
    Long contractId = contract.getContractId();
    // 지급하는 길마다 거래의 키가 다르다. 키의 형식을 제한하기 전에 고객이 만기 지급의 키를 먼저 써 버린 계약도 미지급금으로는
    // 받을 수 있어야 한다. 한 계약에 두 번 지급하는 것은 지급 기록의 유일 제약이 막는다.
    String keyPrefix =
        switch (payoutType) {
          case MATURITY -> "";
          case EARLY_TERMINATION -> "TERMINATED-";
          case UNPAID -> "UNPAID-";
        };
    String label = payoutType == PayoutType.EARLY_TERMINATION ? "중도해지" : "만기";
    TransactionType principalType =
        payoutType == PayoutType.EARLY_TERMINATION
            ? TransactionType.TERMINATED_PRINCIPAL
            : interest == null
                ? TransactionType.UNPAID_PRINCIPAL
                : TransactionType.MATURITY_PRINCIPAL;

    Long principalId =
        credit(
            account,
            principalType,
            contract.getSubscriptionAmount(),
            BigDecimal.ZERO,
            keyPrefix + "PRINCIPAL-" + contractId,
            "%s 원금 지급(계약 %d)"
                .formatted(
                    principalType == TransactionType.UNPAID_PRINCIPAL ? "미지급" : label, contractId),
            paidAt);
    // 원 단위로 버리면 이자가 0원일 수 있다. 0원 거래는 DB 제약(amount > 0)에 걸려 원금까지 막으므로 만들지 않는다.
    Long interestId =
        interest == null || interest.net().signum() == 0
            ? null
            : credit(
                account,
                TransactionType.INTEREST,
                interest.net(),
                interest.totalTax(),
                keyPrefix + "INTEREST-" + contractId,
                "%s 이자 지급(계약 %d)".formatted(label, contractId),
                paidAt);
    return payoutRepository.save(
        new ContractPayout(
            contract,
            payoutType,
            interest,
            account.getAccountId(),
            paidAt,
            principalId,
            interestId,
            idempotencyKey));
  }

  private Long credit(
      Account account,
      TransactionType type,
      BigDecimal amount,
      BigDecimal withholdingTax,
      String key,
      String memo,
      OffsetDateTime paidAt) {
    Transaction transaction =
        new Transaction(type, null, account.getAccountId(), amount, key, memo);
    // 완료한 상태로 한 번에 넣는다. 커밋 전이라 중간 상태는 밖에서 보이지 않는다.
    transaction.complete(paidAt);
    Long transactionId = transactionRepository.save(transaction).getTransactionId();

    account.credit(amount);
    LedgerEntry entry =
        new LedgerEntry(
            account.getAccountId(),
            transactionId,
            EntryType.CREDIT,
            amount,
            account.getCurrentBalanceCache(),
            paidAt);
    switch (type) {
      case INTEREST -> ledgerPosting.postInterest(entry, withholdingTax);
      case UNPAID_PRINCIPAL -> ledgerPosting.post(entry, GlAccount.UNPAID_PRINCIPAL);
      default -> ledgerPosting.post(entry, GlAccount.TIME_DEPOSIT);
    }
    return transactionId;
  }
}
