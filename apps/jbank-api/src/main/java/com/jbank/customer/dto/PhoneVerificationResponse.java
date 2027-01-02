package com.jbank.customer.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record PhoneVerificationResponse(
    String verificationId,
    OffsetDateTime expiresAt,
    @Schema(description = "데모 설정을 켠 환경에서만 있는 인증번호. 실제 문자는 보내지 않는다")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String demoOtpCode) {

  // Spring MVC는 DEBUG·TRACE에서 응답 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "PhoneVerificationResponse[verificationId="
        + verificationId
        + ", expiresAt="
        + expiresAt
        + ", demoOtpCode=***]";
  }
}
