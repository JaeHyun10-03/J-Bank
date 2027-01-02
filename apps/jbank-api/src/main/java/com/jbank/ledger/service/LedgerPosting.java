package com.jbank.ledger.service;

import com.jbank.ledger.domain.GlAccount;
import com.jbank.ledger.domain.GlEntry;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.repository.GlEntryRepository;
import com.jbank.ledger.repository.LedgerEntryRepository;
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

  private final LedgerEntryRepository ledgerEntryRepository;
  private final GlEntryRepository glEntryRepository;

  public LedgerPosting(
      LedgerEntryRepository ledgerEntryRepository, GlEntryRepository glEntryRepository) {
    this.ledgerEntryRepository = ledgerEntryRepository;
    this.glEntryRepository = glEntryRepository;
  }

  /** 잔액을 바꾼 트랜잭션 안에서만 부른다. 하나라도 저장하지 못하면 그 거래 전체가 되돌아간다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void post(LedgerEntry entry, GlAccount counterpart) {
    ledgerEntryRepository.save(entry);
    glEntryRepository.save(GlEntry.counterpartOf(entry, counterpart));
  }
}
