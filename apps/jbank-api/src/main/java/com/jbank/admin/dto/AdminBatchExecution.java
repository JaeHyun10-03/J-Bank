package com.jbank.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/** 배치 실행 한 번. */
public record AdminBatchExecution(
    String executionId,
    BatchJobName job,
    BatchRunStatus status,
    @Schema(description = "기준일(YYYY-MM-DD). 기준일 없이 도는 잡은 null") String runDate,
    OffsetDateTime startedAt,
    @Schema(description = "끝나지 않았으면 null") OffsetDateTime endedAt,
    @Schema(description = "실패한 예외의 종류. 메시지에는 고객의 값이 섞일 수 있어 주지 않는다") String errorType) {}
