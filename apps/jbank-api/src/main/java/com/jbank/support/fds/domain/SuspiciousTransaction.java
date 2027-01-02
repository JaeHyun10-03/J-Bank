package com.jbank.support.fds.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 룰 기반 이상거래 탐지 결과(ERD에 없던 신규 테이블, FR-SUP-003·API-022). 실제 대응은 운영자가 조회해서 판단한다 — 자동 차단은 없다. */
@Entity
@Table(name = "suspicious_transactions")
public class SuspiciousTransaction {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "suspicious_transaction_id")
  private Long suspiciousTransactionId;

  @Column(name = "transaction_id", nullable = false)
  private Long transactionId;

  @Column(name = "account_id", nullable = false)
  private Long accountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "rule_type", nullable = false, length = 40)
  private FdsRuleType ruleType;

  @Column(name = "amount", nullable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(name = "detail", nullable = false, length = 200)
  private String detail;

  @Column(name = "detected_at", nullable = false)
  private OffsetDateTime detectedAt;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "case_status", nullable = false, length = 20)
  private SuspiciousCaseStatus caseStatus;

  @Column(name = "assigned_to")
  private Long assignedTo;

  @Column(name = "assigned_at")
  private OffsetDateTime assignedAt;

  @Column(name = "concluded_by")
  private Long concludedBy;

  @Column(name = "concluded_at")
  private OffsetDateTime concludedAt;

  @Column(name = "conclusion_memo", length = 500)
  private String conclusionMemo;

  protected SuspiciousTransaction() {}

  public SuspiciousTransaction(
      Long transactionId,
      Long accountId,
      FdsRuleType ruleType,
      BigDecimal amount,
      String detail,
      OffsetDateTime detectedAt) {
    this.transactionId = transactionId;
    this.accountId = accountId;
    this.ruleType = ruleType;
    this.amount = amount;
    this.detail = detail;
    this.detectedAt = detectedAt;
    this.createdAt = OffsetDateTime.now();
    this.caseStatus = SuspiciousCaseStatus.OPEN;
  }

  /** 미확인 건의 담당자가 된다. 행을 잠근 뒤에 부른다. */
  public void assign(Long operatorId) {
    requireStatus(SuspiciousCaseStatus.OPEN);
    this.caseStatus = SuspiciousCaseStatus.INVESTIGATING;
    this.assignedTo = operatorId;
    this.assignedAt = OffsetDateTime.now();
  }

  /** 확인 중인 건의 결론을 낸다. 결론은 다시 바꿀 수 없다. 행을 잠근 뒤에 부른다. */
  public void conclude(SuspiciousCaseStatus result, String memo, Long operatorId) {
    requireStatus(SuspiciousCaseStatus.INVESTIGATING);
    this.caseStatus = result;
    this.conclusionMemo = memo;
    this.concludedBy = operatorId;
    this.concludedAt = OffsetDateTime.now();
  }

  private void requireStatus(SuspiciousCaseStatus expected) {
    if (caseStatus != expected) {
      throw new IllegalStateException("처리 상태가 " + expected + "가 아닙니다: " + caseStatus);
    }
  }

  public Long getSuspiciousTransactionId() {
    return suspiciousTransactionId;
  }

  public SuspiciousCaseStatus getCaseStatus() {
    return caseStatus;
  }

  public Long getAssignedTo() {
    return assignedTo;
  }

  public OffsetDateTime getAssignedAt() {
    return assignedAt;
  }

  public Long getConcludedBy() {
    return concludedBy;
  }

  public OffsetDateTime getConcludedAt() {
    return concludedAt;
  }

  public String getConclusionMemo() {
    return conclusionMemo;
  }

  public Long getTransactionId() {
    return transactionId;
  }

  public Long getAccountId() {
    return accountId;
  }

  public FdsRuleType getRuleType() {
    return ruleType;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public String getDetail() {
    return detail;
  }

  public OffsetDateTime getDetectedAt() {
    return detectedAt;
  }

  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }
}
