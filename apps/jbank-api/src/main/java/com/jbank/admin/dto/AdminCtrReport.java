package com.jbank.admin.dto;

import com.jbank.support.ctr.domain.CtrReportStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 고액현금거래 보고대상 한 건. */
public record AdminCtrReport(
    String reportId,
    String customerId,
    String customerName,
    String accountId,
    String accountNumber,
    LocalDate transactionDate,
    @Schema(description = "그 계좌의 하루 입금·출금 합계") BigDecimal totalCashAmount,
    @Schema(description = "LOGGED는 실제 전송 대신 로그로 남긴 상태") CtrReportStatus status,
    OffsetDateTime createdAt) {

  @Override
  public String toString() {
    return "AdminCtrReport[reportId=" + reportId + ", customerName=***, accountNumber=***]";
  }
}
