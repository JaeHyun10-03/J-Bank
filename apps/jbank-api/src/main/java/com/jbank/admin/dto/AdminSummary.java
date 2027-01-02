package com.jbank.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 운영자가 처음 보는 할 일의 건수와 경고. */
public record AdminSummary(
    long openSuspiciousTransactions,
    long pendingReleaseRequests,
    long suspendedAccounts,
    @Schema(description = "마지막 실행이 실패하거나 중단된 배치 잡의 수") long failedBatchJobs,
    @Schema(description = "마지막 원장 대사의 상태") ReconciliationState reconciliation,
    @Schema(description = "일마감의 상태") DailyClosingState dailyClosing) {}
