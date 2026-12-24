package com.jbank.customer.dto;

import com.jbank.customer.domain.IdentityVerificationMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

public record CustomerRegisterRequest(
    @NotBlank String name,
    @NotBlank String loginId,
    @NotBlank String password,
    @NotBlank String residentRegNo,
    @NotNull LocalDate birthDate,
    @NotBlank String phone,
    String address,
    String occupation,
    @NotNull IdentityVerificationMethod identityVerificationMethod,
    String transactionPurpose,
    String fundSource) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다. 비밀번호와 개인정보를 가리고 추적에 쓸 값만 남긴다.
  @Override
  public String toString() {
    return "CustomerRegisterRequest[name=***, loginId="
        + loginId
        + ", password=***, residentRegNo=***, birthDate=***, phone=***, address=***"
        + ", occupation=***, identityVerificationMethod="
        + identityVerificationMethod
        + ", transactionPurpose=***, fundSource=***]";
  }
}
