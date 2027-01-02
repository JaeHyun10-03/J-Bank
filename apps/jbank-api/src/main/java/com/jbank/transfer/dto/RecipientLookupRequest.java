package com.jbank.transfer.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RecipientLookupRequest(@NotBlank @Size(max = 20) String accountNumber) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "RecipientLookupRequest[accountNumber=***]";
  }
}
