package com.jbank.admin.dto;

import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.TransactionDirection;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 운영자가 보는 계좌의 거래. 고객 화면과 달리 인증 대기·취소와 아직 반영되지 않은 입금도 나온다. */
public record AdminTransaction(
    String transactionId,
    TransactionType type,
    TransactionStatus status,
    @Schema(description = "조회한 계좌 기준 방향") TransactionDirection direction,
    BigDecimal amount,
    @Schema(description = "이 거래를 반영한 뒤 이 계좌의 잔액. 인증 대기·취소·반영 전 입금이면 null") BigDecimal balanceAfter,
    String memo,
    @Schema(description = "이체 상대 계좌의 내부 번호. 이체가 아니면 null") String counterpartyAccountId,
    String counterpartyAccountNumber,
    String counterpartyName,
    OffsetDateTime createdAt,
    OffsetDateTime processedAt) {

  @Override
  public String toString() {
    return "AdminTransaction[transactionId=" + transactionId + ", status=" + status + ", 나머지=***]";
  }
}
