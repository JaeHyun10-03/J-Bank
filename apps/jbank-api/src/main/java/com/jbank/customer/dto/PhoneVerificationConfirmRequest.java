package com.jbank.customer.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record PhoneVerificationConfirmRequest(
    @NotNull @Pattern(regexp = "[0-9]{6}", message = "인증번호 6자리를 입력해주세요") String otpCode) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "PhoneVerificationConfirmRequest[otpCode=***]";
  }
}
