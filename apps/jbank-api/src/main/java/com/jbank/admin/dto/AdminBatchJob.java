package com.jbank.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/** 잡 하나의 현황. */
public record AdminBatchJob(
    BatchJobName job,
    @Schema(description = "실행한 적이 없으면 null") AdminBatchExecution lastExecution,
    @Schema(description = "성공한 실행 중 가장 늦은 기준일. 없으면 null") String lastSuccessRunDate,
    @Schema(description = "마지막으로 성공한 시각. 없으면 null") OffsetDateTime lastSucceededAt) {}
