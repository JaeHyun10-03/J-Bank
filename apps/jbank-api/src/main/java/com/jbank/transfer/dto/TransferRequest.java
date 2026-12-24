package com.jbank.transfer.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record TransferRequest(
    @NotBlank String fromAccountNumber,
    @NotBlank String toAccountNumber,
    @NotNull @DecimalMin(value = "0.01", message = "이체 금액은 0보다 커야 합니다") BigDecimal amount,
    @Size(max = 200) String memo) {

  // Spring MVC는 DEBUG·TRACE에서 요청 본문을 toString으로 남긴다. 계좌번호와 메모가 로그로 새지 않게 가린다.
  @Override
  public String toString() {
    return "TransferRequest[fromAccountNumber=***, toAccountNumber=***, amount="
        + amount
        + ", memo=***]";
  }
}
