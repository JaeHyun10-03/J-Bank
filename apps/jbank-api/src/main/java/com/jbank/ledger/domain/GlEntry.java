package com.jbank.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 고객 원장 한 줄의 상대가 되는 은행 쪽 기록. 한 거래에 한 줄이고 세금을 뗀 이자만 예수금 줄이 하나 더 있다. 고객 원장과 같은 문장으로 저장하므로 만드는 생성자가
 * 없다.
 */
@Entity
@Table(name = "gl_entries")
@EntityListeners(LedgerEntryImmutabilityGuard.class)
public class GlEntry {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "gl_entry_id")
  private Long glEntryId;

  @Column(name = "transaction_id", nullable = false)
  private Long transactionId;

  @Enumerated(EnumType.STRING)
  @Column(name = "account_code", nullable = false, length = 30)
  private GlAccount account;

  @Enumerated(EnumType.STRING)
  @Column(name = "entry_type", nullable = false, length = 10)
  private EntryType entryType;

  @Column(name = "amount", nullable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(name = "occurred_at", nullable = false)
  private OffsetDateTime occurredAt;

  protected GlEntry() {}

  public Long getGlEntryId() {
    return glEntryId;
  }

  public Long getTransactionId() {
    return transactionId;
  }

  public GlAccount getAccount() {
    return account;
  }

  public EntryType getEntryType() {
    return entryType;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public OffsetDateTime getOccurredAt() {
    return occurredAt;
  }
}
