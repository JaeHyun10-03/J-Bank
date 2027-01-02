package com.jbank.admin.dto;

import com.jbank.ledger.domain.ClosingMismatchReason;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.GlAccount;
import com.jbank.transfer.domain.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** 일계표. */
public record AdminDailyClosingDetail(
    AdminDailyClosing closing,
    @Schema(description = "계정별 금액. 막힌 날의 금액은 확정된 값이 아니다") List<Balance> balances,
    @Schema(description = "어긋난 거래. 거래번호 순으로 최대 100건") List<ClosingMismatch> mismatches,
    @Schema(description = "늦게 들어온 기록. 최신순으로 최대 100건") List<LateEntry> lateEntries) {

  public record Balance(
      GlAccount account,
      @Schema(description = "잔액이 늘어나는 쪽") EntryType increasesOn,
      BigDecimal openingBalance,
      @Schema(description = "늦게 들어온 기록을 포함한 차변 합") BigDecimal debitTotal,
      @Schema(description = "늦게 들어온 기록을 포함한 대변 합") BigDecimal creditTotal,
      BigDecimal closingBalance,
      BigDecimal lateDebitTotal,
      BigDecimal lateCreditTotal) {}

  public record ClosingMismatch(
      String transactionId,
      TransactionType transactionType,
      BigDecimal amount,
      ClosingMismatchReason reason) {}

  public record LateEntry(
      GlAccount account,
      String transactionId,
      EntryType entryType,
      BigDecimal amount,
      OffsetDateTime occurredAt) {}
}
