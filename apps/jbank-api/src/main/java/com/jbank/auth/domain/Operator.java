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
import org.hibernate.annotations.DynamicUpdate;

/** 은행 운영자. 고객과 표·로그인·토큰을 모두 분리해, 번호가 같아도 서로 바뀌어 해석되지 않는다(ADR 0016). */
// 바뀐 열만 UPDATE한다. 모든 열을 쓰면 그사이 로그아웃이 올린 token_version을 옛 값으로 되돌릴 수 있다.
@DynamicUpdate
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

  @Enumerated(EnumType.STRING)
  @Column(name = "role", nullable = false, length = 20)
  private OperatorRole role;

  @Column(name = "password_change_required", nullable = false)
  private boolean passwordChangeRequired;

  // 이 값이 토큰에 적힌 값과 다르면 토큰을 거절한다. 증가는 OperatorRepository의 UPDATE로만 한다.
  @Column(name = "token_version", nullable = false)
  private long tokenVersion;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  protected Operator() {}

  /**
   * @param passwordChangeRequired 다른 사람이 정해 준 비밀번호면 true. 본인이 바꾸기 전에는 다른 기능을 쓸 수 없다.
   */
  public Operator(
      String loginId, String passwordHash, OperatorRole role, boolean passwordChangeRequired) {
    this.loginId = loginId;
    this.passwordHash = passwordHash;
    this.status = OperatorStatus.ACTIVE;
    this.role = role;
    this.passwordChangeRequired = passwordChangeRequired;
    this.tokenVersion = 0;
    this.createdAt = OffsetDateTime.now();
  }

  public void changeRole(OperatorRole newRole) {
    this.role = newRole;
  }

  public void changeStatus(OperatorStatus newStatus) {
    this.status = newStatus;
  }

  public void changePassword(String newPasswordHash, boolean changeRequired) {
    this.passwordHash = newPasswordHash;
    this.passwordChangeRequired = changeRequired;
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

  public OperatorRole getRole() {
    return role;
  }

  public boolean isPasswordChangeRequired() {
    return passwordChangeRequired;
  }

  public long getTokenVersion() {
    return tokenVersion;
  }

  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }
}
