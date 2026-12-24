package com.jbank.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record OtpVerificationRequest(
    @NotBlank @Pattern(regexp = "\\d{6}", message = "OTP는 6자리 숫자여야 합니다") String otpCode) {

  // Spring MVC는 DEBUG에서 요청 본문을 toString으로 남긴다. record 기본값이면 입력한 코드가 그대로 찍힌다.
  @Override
  public String toString() {
    return "OtpVerificationRequest[otpCode=***]";
  }
}
