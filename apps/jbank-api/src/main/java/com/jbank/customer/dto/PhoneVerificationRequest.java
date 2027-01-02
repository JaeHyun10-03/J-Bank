package com.jbank.customer.dto;

import jakarta.validation.constraints.NotBlank;

public record PhoneVerificationRequest(@NotBlank String phone) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "PhoneVerificationRequest[phone=***]";
  }
}
