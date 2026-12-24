package com.jbank.scheduled.dto;

import com.jbank.scheduled.domain.RepeatType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public record ScheduledTransferRequest(
    @NotBlank @Size(max = 20) String fromAccountNumber,
    @NotBlank @Size(max = 20) String toAccountNumber,
    @NotNull
        @DecimalMin(value = "0.01", message = "이체 금액은 0보다 커야 합니다")
        @Digits(integer = 17, fraction = 2, message = "이체 금액 형식이 올바르지 않습니다")
        BigDecimal amount,
    @Size(max = 200) String memo,
    @NotNull RepeatType repeatType,
    @Schema(description = "ONCE면 보내는 날, MONTHLY면 시작일(당일 또는 그 뒤 첫 지정일에 처음 실행). 내일부터 1년 안") @NotNull
        LocalDate startDate,
    @Schema(description = "MONTHLY일 때 필수. 1~31이고 그 달에 없는 날이면 말일에 실행") Integer dayOfMonth,
    @Schema(description = "MONTHLY일 때 선택. 이 날까지 실행") LocalDate endDate) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다.
  @Override
  public String toString() {
    return "ScheduledTransferRequest[fromAccountNumber=***, toAccountNumber=***, amount="
        + amount
        + ", repeatType="
        + repeatType
        + ", startDate="
        + startDate
        + ", dayOfMonth="
        + dayOfMonth
        + ", endDate="
        + endDate
        + "]";
  }
}
