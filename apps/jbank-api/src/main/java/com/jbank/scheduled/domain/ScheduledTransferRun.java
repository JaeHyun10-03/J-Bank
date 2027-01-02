package com.jbank.scheduled.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

/** 예약이체 한 회차의 실행 결과. 거래 키는 응답과 로그에 내보내지 않는다. */
@Entity
@Table(name = "scheduled_transfer_runs")
public class ScheduledTransferRun {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "run_id")
  private Long runId;

  @Column(name = "scheduled_transfer_id", nullable = false)
  private Long scheduledTransferId;

  @Column(name = "due_date", nullable = false)
  private LocalDate dueDate;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private RunStatus status;

  @Column(name = "transaction_key", nullable = false, length = 64)
  private String transactionKey;

  @Column(name = "transaction_id")
  private Long transactionId;

  @Column(name = "failure_code", length = 60)
  private String failureCode;

  @Column(name = "first_attempted_at", nullable = false)
  private Instant firstAttemptedAt;

  @Column(name = "last_attempted_at", nullable = false)
  private Instant lastAttemptedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected ScheduledTransferRun() {}

  public ScheduledTransferRun(
      Long scheduledTransferId, LocalDate dueDate, String transactionKey, Instant now) {
    this.scheduledTransferId = scheduledTransferId;
    this.dueDate = dueDate;
    this.transactionKey = transactionKey;
    this.status = RunStatus.RETRYING;
    this.firstAttemptedAt = now;
    this.lastAttemptedAt = now;
    this.createdAt = now;
  }

  public void succeed(Long transactionId, Instant now) {
    this.status = RunStatus.SUCCEEDED;
    this.transactionId = transactionId;
    this.failureCode = null;
    this.lastAttemptedAt = now;
  }

  public void retryLater(String failureCode, Instant now) {
    this.status = RunStatus.RETRYING;
    this.failureCode = failureCode;
    this.lastAttemptedAt = now;
  }

  public void fail(String failureCode, Instant now) {
    this.status = RunStatus.FAILED;
    this.failureCode = failureCode;
    this.lastAttemptedAt = now;
  }

  /** 재시도를 기다리다 날짜가 바뀌었다. 시도하지 않았으므로 시도 시각과 실패 이유는 마지막 시도의 것을 둔다. */
  public void giveUp() {
    this.status = RunStatus.FAILED;
  }

  public void cancel() {
    this.status = RunStatus.CANCELLED;
  }

  public Long getRunId() {
    return runId;
  }

  public Long getScheduledTransferId() {
    return scheduledTransferId;
  }

  public LocalDate getDueDate() {
    return dueDate;
  }

  public RunStatus getStatus() {
    return status;
  }

  public String getTransactionKey() {
    return transactionKey;
  }

  public Long getTransactionId() {
    return transactionId;
  }

  public String getFailureCode() {
    return failureCode;
  }

  public Instant getFirstAttemptedAt() {
    return firstAttemptedAt;
  }

  public Instant getLastAttemptedAt() {
    return lastAttemptedAt;
  }
}
