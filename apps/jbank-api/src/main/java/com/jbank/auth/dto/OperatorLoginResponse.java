package com.jbank.auth.dto;

import com.jbank.auth.domain.OperatorRole;
import java.time.OffsetDateTime;

public record OperatorLoginResponse(
    String operatorId,
    String loginId,
    OperatorRole role,
    boolean passwordChangeRequired,
    OffsetDateTime expiresAt,
    String csrfToken) {

  // 요청과 같은 이유로 위조 방지 토큰을 가린다.
  @Override
  public String toString() {
    return "OperatorLoginResponse[operatorId="
        + operatorId
        + ", loginId="
        + loginId
        + ", role="
        + role
        + ", passwordChangeRequired="
        + passwordChangeRequired
        + ", expiresAt="
        + expiresAt
        + ", csrfToken=***]";
  }
}
