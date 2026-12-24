package com.jbank.scheduled.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.jbank.scheduled.domain.RepeatType;
import com.jbank.scheduled.domain.ScheduledTransferStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record ScheduledTransferResponse(
    String scheduledTransferId,
    ScheduledTransferStatus status,
    RepeatType repeatType,
    Integer dayOfMonth,
    LocalDate startDate,
    LocalDate endDate,
    @Schema(description = "다음 실행일. 끝났거나 취소됐으면 null") LocalDate nextDueDate,
    @Schema(description = "다음 실행 시각. 잔액 부족으로 재시도를 기다리면 재시도 시각") Instant nextRunAt,
    BigDecimal amount,
    String memo,
    String fromAccountNumber,
    String toAccountNumber,
    String recipientName,
    @Schema(description = "인증번호 만료 시각. 인증이 필요 없는 예약이면 null") Instant otpExpiresAt,
    @Schema(description = "마지막 회차의 결과. 실행한 적이 없으면 null") ScheduledTransferRunResponse lastRun,
    @Schema(description = "데모용 인증번호. 데모 설정을 켠 환경에서 처음 등록한 응답에만 있다")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String demoOtpCode) {

  public ScheduledTransferResponse withDemoOtpCode(String code) {
    return new ScheduledTransferResponse(
        scheduledTransferId,
        status,
        repeatType,
        dayOfMonth,
        startDate,
        endDate,
        nextDueDate,
        nextRunAt,
        amount,
        memo,
        fromAccountNumber,
        toAccountNumber,
        recipientName,
        otpExpiresAt,
        lastRun,
        code);
  }

  // Spring MVC는 DEBUG·TRACE에서 응답 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "ScheduledTransferResponse[scheduledTransferId="
        + scheduledTransferId
        + ", status="
        + status
        + ", nextDueDate="
        + nextDueDate
        + ", fromAccountNumber=***, toAccountNumber=***, recipientName=***, demoOtpCode=***]";
  }
}
