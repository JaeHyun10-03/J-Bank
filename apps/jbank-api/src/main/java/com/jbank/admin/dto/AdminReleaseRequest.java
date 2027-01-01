package com.jbank.admin.dto;

import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.ReleaseRequestStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

public record AdminReleaseRequest(
    String releaseRequestId,
    ReleaseRequestStatus status,
    String reason,
    String requestedBy,
    String requestedByLoginId,
    OffsetDateTime requestedAt,
    @Schema(description = "승인·반려·취소한 운영자. 저절로 닫혔으면 null") String decidedBy,
    String decidedByLoginId,
    OffsetDateTime decidedAt,
    String decisionReason,
    String accountId,
    String accountNumber,
    AccountStatus accountStatus,
    String customerId,
    String customerName) {

  @Override
  public String toString() {
    return "AdminReleaseRequest[releaseRequestId="
        + releaseRequestId
        + ", status="
        + status
        + ", 나머지=***]";
  }
}
