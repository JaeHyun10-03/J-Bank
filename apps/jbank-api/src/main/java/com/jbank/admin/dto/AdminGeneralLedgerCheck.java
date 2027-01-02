package com.jbank.admin.dto;

import com.jbank.support.reconciliation.domain.GeneralLedgerCheck;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** 원장 대사 중 은행 쪽 기록과 마감의 검사. 항목마다 두 값과 같은지를 준다. */
public record AdminGeneralLedgerCheck(
    @Schema(description = "기초잔액 뒤 모든 계정의 차변 합") BigDecimal debitTotal,
    @Schema(description = "기초잔액 뒤 모든 계정의 대변 합") BigDecimal creditTotal,
    boolean balanced,
    @Schema(description = "정기예금 계정의 잔액") BigDecimal timeDepositBalance,
    @Schema(description = "가입 중인 계약의 합") BigDecimal activeContractTotal,
    boolean timeDepositMatched,
    @Schema(description = "마지막 마감의 보통예금 잔액") BigDecimal closedDepositBalance,
    @Schema(description = "마지막 마감의 시각까지의 고객 원장 합. 다음 마감에 들어갈 늦은 기록은 뺀다")
        BigDecimal closedLedgerTotal,
    boolean closedDepositMatched,
    @Schema(description = "다음 마감에 들어갈 늦은 기록의 수. 문제가 아니다") long pendingLateEntryCount) {

  static AdminGeneralLedgerCheck from(GeneralLedgerCheck check) {
    return check == null
        ? null
        : new AdminGeneralLedgerCheck(
            check.debitTotal(),
            check.creditTotal(),
            check.balanced(),
            check.timeDepositBalance(),
            check.activeContractTotal(),
            check.timeDepositMatched(),
            check.closedDepositBalance(),
            check.closedLedgerTotal(),
            check.closedDepositMatched(),
            check.pendingLateEntryCount());
  }
}
