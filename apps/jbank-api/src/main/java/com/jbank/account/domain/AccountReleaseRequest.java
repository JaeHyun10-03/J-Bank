package com.jbank.account.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * 정지·휴면 계좌를 정상으로 되돌려 달라는 요청. 요청하지 않은 다른 운영자가 승인해야 계좌가 풀린다.
 *
 * <p>상태를 바꾸기 전에 반드시 계좌를 먼저 잠근다(계좌 → 해제 요청). 계좌 정지·해지와 순서가 같아야 교착이 나지 않는다.
 */
@Entity
@Table(name = "account_release_requests")
public class AccountReleaseRequest {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "release_request_id")
  private Long releaseRequestId;

  @Column(name = "account_id", nullable = false)
  private Long accountId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ReleaseRequestStatus status;

  @Column(name = "reason", nullable = false, length = 200)
  private String reason;

  @Column(name = "requested_by", nullable = false)
  private Long requestedBy;

  @Column(name = "requested_at", nullable = false)
  private OffsetDateTime requestedAt;

  @Column(name = "decided_by")
  private Long decidedBy;

  @Column(name = "decided_at")
  private OffsetDateTime decidedAt;

  @Column(name = "decision_reason", length = 200)
  private String decisionReason;

  protected AccountReleaseRequest() {}

  public AccountReleaseRequest(Long accountId, String reason, Long requestedBy) {
    this.accountId = accountId;
    this.status = ReleaseRequestStatus.PENDING;
    this.reason = reason;
    this.requestedBy = requestedBy;
    this.requestedAt = OffsetDateTime.now();
  }

  /**
   * @param decidedBy 처리한 운영자. 저절로 닫혔으면 null
   */
  public void decide(ReleaseRequestStatus result, Long decidedBy, String decisionReason) {
    if (!isPending()) {
      throw new IllegalStateException("이미 처리한 해제 요청입니다: " + releaseRequestId);
    }
    this.status = result;
    this.decidedBy = decidedBy;
    this.decidedAt = OffsetDateTime.now();
    this.decisionReason = decisionReason;
  }

  public boolean isPending() {
    return status == ReleaseRequestStatus.PENDING;
  }

  public Long getReleaseRequestId() {
    return releaseRequestId;
  }

  public Long getAccountId() {
    return accountId;
  }

  public ReleaseRequestStatus getStatus() {
    return status;
  }

  public String getReason() {
    return reason;
  }

  public Long getRequestedBy() {
    return requestedBy;
  }

  public OffsetDateTime getRequestedAt() {
    return requestedAt;
  }

  public Long getDecidedBy() {
    return decidedBy;
  }

  public OffsetDateTime getDecidedAt() {
    return decidedAt;
  }

  public String getDecisionReason() {
    return decisionReason;
  }
}
