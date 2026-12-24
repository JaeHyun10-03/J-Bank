package com.jbank.auth.dto;

import java.time.OffsetDateTime;

public record RefreshResponse(OffsetDateTime accessTokenExpiresAt, String csrfToken) {

  // 응답 본문도 toString으로 로그에 남는다. 위조 방지 토큰을 가린다.
  @Override
  public String toString() {
    return "RefreshResponse[accessTokenExpiresAt=" + accessTokenExpiresAt + ", csrfToken=***]";
  }
}
