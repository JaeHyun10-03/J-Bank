package com.jbank.auth.dto;

import com.jbank.auth.domain.OperatorRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// 비밀번호 길이는 글자 수와 바이트 수를 함께 봐야 해서 서비스에서 확인한다.
public record OperatorCreateRequest(
    @NotBlank @Size(max = 50) String loginId,
    @NotNull OperatorRole role,
    @NotBlank String temporaryPassword) {

  // Spring MVC는 DEBUG에서 요청 본문을 toString으로 남긴다. 비밀번호가 로그로 새지 않게 가린다.
  @Override
  public String toString() {
    return "OperatorCreateRequest[loginId="
        + loginId
        + ", role="
        + role
        + ", temporaryPassword=***]";
  }
}
