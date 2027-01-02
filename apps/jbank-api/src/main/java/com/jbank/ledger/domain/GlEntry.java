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

/** 고객 원장 한 줄의 상대가 되는 은행 쪽 기록. 한 거래에 한 줄이고, 고객 원장과 같은 트랜잭션에서 남긴다. */
@Entity
@Table(name = "gl_entries")
@EntityListeners(LedgerEntryImmutabilityGuard.class)
public class GlEntry {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "gl_entry_id")
  private Long glEntryId;

  @Column(name = "transaction_id", nullable = false, unique = true)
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

  private GlEntry(
      Long transactionId,
      GlAccount account,
      EntryType entryType,
      BigDecimal amount,
      OffsetDateTime occurredAt) {
    this.transactionId = transactionId;
    this.account = account;
    this.entryType = entryType;
    this.amount = amount;
    this.occurredAt = occurredAt;
  }

  /** 고객 원장의 반대편. 금액과 시각을 그대로 옮기므로 두 기록이 어긋날 수 없다. */
  public static GlEntry counterpartOf(LedgerEntry entry, GlAccount account) {
    return new GlEntry(
        entry.getTransactionId(),
        account,
        entry.getEntryType() == EntryType.DEBIT ? EntryType.CREDIT : EntryType.DEBIT,
        entry.getAmount(),
        entry.getOccurredAt());
  }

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
