package com.jbank.admin.dto;

import com.jbank.support.reconciliation.domain.AccountMismatch;
import com.jbank.support.reconciliation.domain.ReconciliationRun;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

public record AdminReconciliationDetail(
    AdminReconciliation result,
    @Schema(description = "은행 쪽 기록과 마감의 검사. 이 검사가 없던 때의 결과이면 null")
        AdminGeneralLedgerCheck generalLedger,
    @Schema(description = "어긋난 계좌. 계좌 번호 순으로 최대 100건") List<Mismatch> mismatches) {

  public record Mismatch(String accountId, BigDecimal cachedBalance, BigDecimal ledgerBalance) {

    static Mismatch from(AccountMismatch mismatch) {
      return new Mismatch(
          String.valueOf(mismatch.accountId()), mismatch.cachedBalance(), mismatch.ledgerBalance());
    }
  }

  public static AdminReconciliationDetail from(ReconciliationRun run) {
    return new AdminReconciliationDetail(
        AdminReconciliation.from(run),
        AdminGeneralLedgerCheck.from(run.getGeneralLedger()),
        run.getMismatches().stream().map(Mismatch::from).toList());
  }
}
