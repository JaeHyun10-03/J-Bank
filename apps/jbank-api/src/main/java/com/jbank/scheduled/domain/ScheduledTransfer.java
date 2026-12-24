package com.jbank.scheduled.domain;

import com.jbank.global.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** 예약·자동이체 등록 한 건. 상태를 바꾸는 메서드는 이 행을 잠근 트랜잭션에서만 부른다. */
@Entity
@Table(name = "scheduled_transfers")
public class ScheduledTransfer {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "scheduled_transfer_id")
  private Long scheduledTransferId;

  @Column(name = "customer_id", nullable = false)
  private Long customerId;

  @Column(name = "from_account_id", nullable = false)
  private Long fromAccountId;

  @Column(name = "to_account_id", nullable = false)
  private Long toAccountId;

  @Column(name = "amount", nullable = false, precision = 19, scale = 2)
  private BigDecimal amount;

  @Column(name = "memo", length = 200)
  private String memo;

  @Enumerated(EnumType.STRING)
  @Column(name = "repeat_type", nullable = false, length = 10)
  private RepeatType repeatType;

  @Column(name = "day_of_month")
  private Integer dayOfMonth;

  @Column(name = "start_date", nullable = false)
  private LocalDate startDate;

  @Column(name = "end_date")
  private LocalDate endDate;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ScheduledTransferStatus status;

  @Column(name = "next_due_date")
  private LocalDate nextDueDate;

  @Column(name = "next_run_at")
  private Instant nextRunAt;

  @Column(name = "otp_expires_at")
  private Instant otpExpiresAt;

  @Column(name = "activated_at")
  private Instant activatedAt;

  @Column(name = "idempotency_key", nullable = false, length = 64)
  private String idempotencyKey;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected ScheduledTransfer() {}

  /**
   * @param otpExpiresAt 인증이 필요하면 만료 시각, 아니면 null. null이면 바로 시작한다.
   */
  public ScheduledTransfer(
      Long customerId,
      Long fromAccountId,
      Long toAccountId,
      BigDecimal amount,
      String memo,
      RepeatType repeatType,
      Integer dayOfMonth,
      LocalDate startDate,
      LocalDate endDate,
      LocalDate firstDueDate,
      Instant otpExpiresAt,
      String idempotencyKey,
      Instant now) {
    this.customerId = customerId;
    this.fromAccountId = fromAccountId;
    this.toAccountId = toAccountId;
    this.amount = amount;
    this.memo = memo;
    this.repeatType = repeatType;
    this.dayOfMonth = dayOfMonth;
    this.startDate = startDate;
    this.endDate = endDate;
    this.nextDueDate = firstDueDate;
    this.otpExpiresAt = otpExpiresAt;
    this.idempotencyKey = idempotencyKey;
    this.createdAt = now;
    if (otpExpiresAt == null) {
      start(now);
    } else {
      this.status = ScheduledTransferStatus.PENDING_OTP;
      this.updatedAt = now;
    }
  }

  /** 인증을 확인해도 되는 상태인지 본다. 이미 끝난 예약은 409, 유효시간이 지난 예약은 410이다. */
  public void requireOtpPending(Instant now) {
    if (status != ScheduledTransferStatus.PENDING_OTP) {
      throw new ScheduledTransferException(ErrorCode.TXN_005_TRANSACTION_NOT_PENDING);
    }
    if (!now.isBefore(otpExpiresAt)) {
      throw new ScheduledTransferException(ErrorCode.AUTH_005_OTP_EXPIRED);
    }
  }

  public void confirmOtp(Instant now) {
    requireOtpPending(now);
    start(now);
  }

  /** 이미 취소됐으면 그대로 두고, 더 멈출 회차가 없으면 거절한다. */
  public void cancel(Instant now) {
    if (status == ScheduledTransferStatus.CANCELLED) {
      return;
    }
    if (status == ScheduledTransferStatus.COMPLETED) {
      throw new ScheduledTransferException(ErrorCode.TXN_005_TRANSACTION_NOT_PENDING);
    }
    finish(ScheduledTransferStatus.CANCELLED, now);
  }

  /** 이 회차가 끝났다(성공이든 실패든). 다음 회차로 넘어가거나, 더 없으면 완료한다. */
  public void advance(Instant now) {
    if (repeatType == RepeatType.ONCE) {
      finish(ScheduledTransferStatus.COMPLETED, now);
      return;
    }
    LocalDate next = ScheduledTransferDates.nextMonthlyDueDate(nextDueDate, dayOfMonth);
    if (endDate != null && next.isAfter(endDate)) {
      finish(ScheduledTransferStatus.COMPLETED, now);
      return;
    }
    this.nextDueDate = next;
    this.nextRunAt = ScheduledTransferDates.runAt(next);
    this.updatedAt = now;
  }

  /** 같은 회차를 나중에 다시 시도한다. */
  public void retryAt(Instant retryAt, Instant now) {
    this.nextRunAt = retryAt;
    this.updatedAt = now;
  }

  private void start(Instant now) {
    this.status = ScheduledTransferStatus.ACTIVE;
    this.nextRunAt = ScheduledTransferDates.runAt(nextDueDate);
    this.activatedAt = now;
    this.updatedAt = now;
  }

  private void finish(ScheduledTransferStatus finished, Instant now) {
    this.status = finished;
    this.nextDueDate = null;
    this.nextRunAt = null;
    this.updatedAt = now;
  }

  public Long getScheduledTransferId() {
    return scheduledTransferId;
  }

  public Long getCustomerId() {
    return customerId;
  }

  public Long getFromAccountId() {
    return fromAccountId;
  }

  public Long getToAccountId() {
    return toAccountId;
  }

  public BigDecimal getAmount() {
    return amount;
  }

  public String getMemo() {
    return memo;
  }

  public RepeatType getRepeatType() {
    return repeatType;
  }

  public Integer getDayOfMonth() {
    return dayOfMonth;
  }

  public LocalDate getStartDate() {
    return startDate;
  }

  public LocalDate getEndDate() {
    return endDate;
  }

  public ScheduledTransferStatus getStatus() {
    return status;
  }

  public LocalDate getNextDueDate() {
    return nextDueDate;
  }

  public Instant getNextRunAt() {
    return nextRunAt;
  }

  public Instant getOtpExpiresAt() {
    return otpExpiresAt;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
