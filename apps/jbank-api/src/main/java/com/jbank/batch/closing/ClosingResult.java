package com.jbank.batch.closing;

import com.jbank.ledger.domain.ClosingBlockReason;
import java.time.LocalDate;

/**
 * 하루를 마감한 결과.
 *
 * @param blockedReason 마감했으면 null이다.
 */
record ClosingResult(
    LocalDate date, ClosingBlockReason blockedReason, long mismatchCount, long lateEntryCount) {

  boolean blocked() {
    return blockedReason != null;
  }
}
