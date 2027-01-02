package com.jbank.transfer.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jbank.transfer.domain.TransactionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record TransferResponse(
    String transactionId,
    TransactionStatus status,
    BigDecimal fromAccountBalanceAfter,
    OffsetDateTime processedAt,
    @Schema(description = "데모용 인증번호. 실제 문자를 보내지 않는 데모 환경에서 설정을 켰을 때, 처음 인증 대기로 바뀐 응답에만 있다.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String demoOtpCode) {

  /** 인증번호를 담지 않는 응답. 즉시 완료, 멱등 재요청, 인증 완료, 데모 설정이 꺼진 인증 대기가 모두 이것이다. */
  public TransferResponse(
      String transactionId,
      TransactionStatus status,
      BigDecimal fromAccountBalanceAfter,
      OffsetDateTime processedAt) {
    this(transactionId, status, fromAccountBalanceAfter, processedAt, null);
  }

  public TransferResponse withDemoOtpCode(String code) {
    return new TransferResponse(transactionId, status, fromAccountBalanceAfter, processedAt, code);
  }

  // Spring MVC는 DEBUG에서 응답 본문을 toString으로 남긴다. 인증번호가 로그로 새지 않게 가린다.
  @Override
  public String toString() {
    return "TransferResponse[transactionId="
        + transactionId
        + ", status="
        + status
        + ", fromAccountBalanceAfter="
        + fromAccountBalanceAfter
        + ", processedAt="
        + processedAt
        + ", demoOtpCode="
        + (demoOtpCode == null ? "null" : "***")
        + "]";
  }
}
