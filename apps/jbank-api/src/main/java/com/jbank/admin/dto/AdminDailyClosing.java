package com.jbank.admin.dto;

import com.jbank.ledger.domain.ClosingBlockReason;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 하루의 마감 한 건. */
public record AdminDailyClosing(
    String closingId,
    @Schema(description = "OPENING은 회계를 시작한 시각의 기초잔액이고 DAILY는 하루의 마감") Type type,
    LocalDate date,
    @Schema(description = "BLOCKED는 확정하지 못한 날") Status status,
    @Schema(description = "마감한 구간의 시작. 기초잔액은 null") OffsetDateTime periodStart,
    @Schema(description = "마감한 구간의 끝. 이 시각은 들어가지 않는다") OffsetDateTime periodEnd,
    @Schema(description = "막힌 이유. 마감했으면 null") ClosingBlockReason blockedReason,
    @Schema(description = "어긋난 거래의 전체 수") long mismatchCount,
    @Schema(description = "앞 구간의 시각으로 늦게 들어와 이 마감에 넣은 기록의 수") long lateEntryCount,
    OffsetDateTime finishedAt) {

  public enum Type {
    OPENING,
    DAILY
  }

  public enum Status {
    CLOSED,
    BLOCKED
  }
}
