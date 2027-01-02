package com.jbank.auth.dto;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import java.time.OffsetDateTime;

public record OperatorResponse(
    String operatorId,
    String loginId,
    OperatorRole role,
    OperatorStatus status,
    boolean passwordChangeRequired,
    OffsetDateTime createdAt) {

  public static OperatorResponse from(Operator operator) {
    return new OperatorResponse(
        String.valueOf(operator.getOperatorId()),
        operator.getLoginId(),
        operator.getRole(),
        operator.getStatus(),
        operator.isPasswordChangeRequired(),
        operator.getCreatedAt());
  }
}
