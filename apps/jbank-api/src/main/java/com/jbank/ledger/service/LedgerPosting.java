package com.jbank.ledger.service;

import com.jbank.ledger.domain.GlAccount;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.repository.GlEntryRepository;
import java.math.BigDecimal;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 고객 원장과 은행 쪽 기록을 함께 남긴다. 둘을 따로 저장하게 두면 한쪽만 남는 코드가 생길 수 있다. 이체는 양쪽이 모두 고객 계좌라 이 클래스를 쓰지 않는다.
 *
 * <p>계정의 잔액은 고치지 않는다. 고치면 모든 입금이 현금 계정 한 행에서 줄을 선다. 기록만 쌓고 일마감이 더한다.
 */
@Component
public class LedgerPosting {

  private final GlEntryRepository glEntryRepository;

  public LedgerPosting(GlEntryRepository glEntryRepository) {
    this.glEntryRepository = glEntryRepository;
  }

  /** 잔액을 바꾼 트랜잭션 안에서만 부른다. 하나라도 저장하지 못하면 그 거래 전체가 되돌아간다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void post(LedgerEntry entry, GlAccount counterpart) {
    save(entry, counterpart, BigDecimal.ZERO);
  }

  /**
   * 세금을 뗀 이자의 입금을 남긴다.
   *
   * @param entry 고객이 실제로 받는 세후 금액.
   * @param withholdingTax 뗀 세금. 은행의 비용은 세후 금액과 세금을 더한 세전 이자다.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void postInterest(LedgerEntry entry, BigDecimal withholdingTax) {
    save(entry, GlAccount.INTEREST_EXPENSE, withholdingTax);
  }

  private void save(LedgerEntry entry, GlAccount counterpart, BigDecimal withholdingTax) {
    glEntryRepository.saveWithCustomerEntry(
        entry.getAccountId(),
        entry.getTransactionId(),
        entry.getEntryType().name(),
        entry.getAmount(),
        entry.getBalanceAfterSnapshot(),
        entry.getOccurredAt(),
        entry.getCreatedAt(),
        counterpart.name(),
        withholdingTax);
  }
}
