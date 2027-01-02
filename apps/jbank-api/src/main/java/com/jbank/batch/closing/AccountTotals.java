package com.jbank.batch.closing;

import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.GlAccount;
import java.math.BigDecimal;

/**
 * 한 계정의 하루 합계.
 *
 * @param debit 차변 합. 늦게 들어온 기록을 포함한다.
 * @param credit 대변 합. 늦게 들어온 기록을 포함한다.
 * @param lateDebit 차변 중 늦게 들어온 몫.
 * @param lateCredit 대변 중 늦게 들어온 몫.
 */
record AccountTotals(
    GlAccount account,
    BigDecimal debit,
    BigDecimal credit,
    BigDecimal lateDebit,
    BigDecimal lateCredit) {

  static AccountTotals none(GlAccount account) {
    return new AccountTotals(
        account, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
  }

  /** 잔액은 계정이 늘어나는 쪽을 양수로 적는다. */
  BigDecimal closingBalance(BigDecimal openingBalance) {
    BigDecimal change =
        account.increasesOn() == EntryType.DEBIT ? debit.subtract(credit) : credit.subtract(debit);
    return openingBalance.add(change);
  }
}
