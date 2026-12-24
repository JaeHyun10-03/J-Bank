package com.jbank.transfer.dto;

public record RecipientResponse(String accountNumber, String recipientName) {

  // Spring MVC는 DEBUG·TRACE에서 응답 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "RecipientResponse[accountNumber=***, recipientName=***]";
  }
}
