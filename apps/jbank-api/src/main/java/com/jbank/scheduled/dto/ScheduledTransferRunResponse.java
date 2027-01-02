package com.jbank.scheduled.dto;

import com.jbank.scheduled.domain.RunStatus;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;

public record ScheduledTransferRunResponse(
    @Schema(description = "예정일") LocalDate dueDate,
    RunStatus status,
    @Schema(description = "마지막으로 실행을 시도한 시각. 성공했으면 실제 실행 시각") Instant attemptedAt,
    @Schema(description = "실패 이유 코드. 성공이면 null") String failureCode,
    @Schema(description = "성공한 이체의 거래 ID") String transactionId) {

  public static ScheduledTransferRunResponse from(ScheduledTransferRun run) {
    return new ScheduledTransferRunResponse(
        run.getDueDate(),
        run.getStatus(),
        run.getLastAttemptedAt(),
        run.getFailureCode(),
        run.getTransactionId() == null ? null : String.valueOf(run.getTransactionId()));
  }
}
