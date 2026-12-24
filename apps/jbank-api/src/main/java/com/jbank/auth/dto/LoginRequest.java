package com.jbank.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(@NotBlank String loginId, @NotBlank String password) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다. 비밀번호가 로그로 새지 않게 가린다.
  @Override
  public String toString() {
    return "LoginRequest[loginId=" + loginId + ", password=***]";
  }
}
