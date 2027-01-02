package com.jbank.admin.dto;

import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import com.jbank.support.fds.domain.SuspiciousTransaction;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;

public record AdminSuspiciousTransaction(
    String suspiciousTransactionId,
    String transactionId,
    String accountId,
    String accountNumber,
    FdsRuleType ruleType,
    BigDecimal amount,
    String detail,
    OffsetDateTime detectedAt,
    SuspiciousCaseStatus status,
    @Schema(description = "담당자. 미확인이면 null") String assignedTo,
    String assignedToLoginId,
    OffsetDateTime assignedAt,
    String concludedBy,
    String concludedByLoginId,
    OffsetDateTime concludedAt,
    String memo) {

  public static AdminSuspiciousTransaction of(
      SuspiciousTransaction row, Map<Long, String> accountNumbers, Map<Long, String> loginIds) {
    return new AdminSuspiciousTransaction(
        String.valueOf(row.getSuspiciousTransactionId()),
        String.valueOf(row.getTransactionId()),
        String.valueOf(row.getAccountId()),
        accountNumbers.get(row.getAccountId()),
        row.getRuleType(),
        row.getAmount(),
        row.getDetail(),
        row.getDetectedAt(),
        row.getCaseStatus(),
        text(row.getAssignedTo()),
        row.getAssignedTo() == null ? null : loginIds.get(row.getAssignedTo()),
        row.getAssignedAt(),
        text(row.getConcludedBy()),
        row.getConcludedBy() == null ? null : loginIds.get(row.getConcludedBy()),
        row.getConcludedAt(),
        row.getConclusionMemo());
  }

  private static String text(Long id) {
    return id == null ? null : id.toString();
  }

  @Override
  public String toString() {
    return "AdminSuspiciousTransaction[suspiciousTransactionId="
        + suspiciousTransactionId
        + ", status="
        + status
        + ", 나머지=***]";
  }
}
