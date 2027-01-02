package com.jbank.batch.closing;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.ledger.domain.ClosingBlockReason;
import com.jbank.ledger.domain.GlAccount;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 거래별 규칙을 모두 통과한 뒤의 마지막 확인. 실제 거래로는 만들 수 없는 상태라 판정만 떼어 시험한다. */
class DailyClosingServiceTest {

  @Test
  void 어긋난_거래가_없어도_차변과_대변의_합이_다르면_막는다() {
    assertThat(
            DailyClosingService.blockedReason(
                0, List.of(totals(GlAccount.CASH, "100", "0"), demand("0", "99.99"))))
        .isEqualTo(ClosingBlockReason.UNBALANCED);
  }

  @Test
  void 합이_같으면_막지_않는다() {
    assertThat(
            DailyClosingService.blockedReason(
                0, List.of(totals(GlAccount.CASH, "100.00", "0"), demand("0", "100"))))
        .isNull();
  }

  @Test
  void 합이_같아도_어긋난_거래가_있으면_막는다() {
    assertThat(
            DailyClosingService.blockedReason(
                1, List.of(totals(GlAccount.CASH, "100", "0"), demand("0", "100"))))
        .isEqualTo(ClosingBlockReason.MISMATCHED_ENTRIES);
  }

  @Test
  void 잔액은_계정이_늘어나는_쪽을_양수로_더한다() {
    BigDecimal opening = new BigDecimal("1000");
    assertThat(totals(GlAccount.CASH, "300", "100").closingBalance(opening))
        .isEqualByComparingTo("1200");
    assertThat(demand("300", "100").closingBalance(opening)).isEqualByComparingTo("800");
  }

  private static AccountTotals demand(String debit, String credit) {
    return totals(GlAccount.DEMAND_DEPOSIT, debit, credit);
  }

  private static AccountTotals totals(GlAccount account, String debit, String credit) {
    return new AccountTotals(
        account, new BigDecimal(debit), new BigDecimal(credit), BigDecimal.ZERO, BigDecimal.ZERO);
  }
}
