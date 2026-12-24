package com.jbank.auth.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/** 은행 운영자. 고객과 표·로그인·토큰을 모두 분리해, 번호가 같아도 서로 바뀌어 해석되지 않는다(ADR 0016). */
@Entity
@Table(name = "operators")
public class Operator {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "operator_id")
  private Long operatorId;

  @Column(name = "login_id", nullable = false, unique = true, length = 50)
  private String loginId;

  @Column(name = "password_hash", nullable = false, length = 255)
  private String passwordHash;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private OperatorStatus status;

  // 이 값이 토큰에 적힌 값과 다르면 토큰을 거절한다. 증가는 OperatorRepository의 UPDATE로만 한다.
  @Column(name = "token_version", nullable = false)
  private long tokenVersion;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  protected Operator() {}

  public Operator(String loginId, String passwordHash) {
    this.loginId = loginId;
    this.passwordHash = passwordHash;
    this.status = OperatorStatus.ACTIVE;
    this.tokenVersion = 0;
    this.createdAt = OffsetDateTime.now();
  }

  public Long getOperatorId() {
    return operatorId;
  }

  public String getLoginId() {
    return loginId;
  }

  public String getPasswordHash() {
    return passwordHash;
  }

  public OperatorStatus getStatus() {
    return status;
  }

  public long getTokenVersion() {
    return tokenVersion;
  }

  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }
}
