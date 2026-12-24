package com.jbank.customer.dto;

import jakarta.validation.constraints.NotBlank;

public record EddRegisterRequest(
    @NotBlank String transactionPurpose,
    @NotBlank String fundSource,
    @NotBlank String supportingDocumentRef) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다. 고객확인 정보가 로그로 새지 않게 가린다.
  @Override
  public String toString() {
    return "EddRegisterRequest[transactionPurpose=***, fundSource=***, supportingDocumentRef=***]";
  }
}
