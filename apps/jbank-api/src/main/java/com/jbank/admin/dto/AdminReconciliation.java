package com.jbank.admin.dto;

import com.jbank.support.reconciliation.domain.ReconciliationRun;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 원장 대사 한 번의 결과. */
public record AdminReconciliation(
    String reconciliationId,
    OffsetDateTime finishedAt,
    int checkedAccounts,
    int mismatchedAccounts,
    BigDecimal transferDebitTotal,
    BigDecimal transferCreditTotal,
    BigDecimal unappliedCreditTotal,
    @Schema(description = "이체의 차변 합이 대변 합과 미반영 입금의 합과 같은가") boolean transferBalanced,
    @Schema(description = "1분 넘게 반영되지 않은 입금의 수") long staleCreditCount,
    @Schema(description = "확인이 필요한 결과인가") boolean problem) {

  public static AdminReconciliation from(ReconciliationRun run) {
    return new AdminReconciliation(
        String.valueOf(run.getRunId()),
        run.getFinishedAt(),
        run.getCheckedAccounts(),
        run.getMismatchedAccounts(),
        run.getTransferDebitTotal(),
        run.getTransferCreditTotal(),
        run.getUnappliedCreditTotal(),
        run.isTransferBalanced(),
        run.getStaleCreditCount(),
        run.hasProblem());
  }
}
