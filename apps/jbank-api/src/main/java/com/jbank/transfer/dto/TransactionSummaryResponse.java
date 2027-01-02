package com.jbank.transfer.dto;

import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record TransactionSummaryResponse(
    String transactionId,
    TransactionType type,
    BigDecimal amount,
    TransactionStatus status,
    String memo,
    OffsetDateTime processedAt,
    OffsetDateTime createdAt,
    @Schema(description = "조회한 계좌 기준 방향") TransactionDirection direction,
    @Schema(description = "이체 상대방 이름. 이체가 아니면 null") String counterpartyName,
    @Schema(description = "이체 상대방 계좌번호. 이체가 아니면 null") String counterpartyAccountNumber,
    @Schema(description = "이 거래를 반영한 뒤 이 계좌의 잔액. 인증 대기·취소처럼 원장이 없으면 null")
        BigDecimal balanceAfter) {

  // Spring MVC는 DEBUG·TRACE에서 응답 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "TransactionSummaryResponse[transactionId="
        + transactionId
        + ", type="
        + type
        + ", status="
        + status
        + ", direction="
        + direction
        + ", counterpartyName=***, counterpartyAccountNumber=***]";
  }
}
