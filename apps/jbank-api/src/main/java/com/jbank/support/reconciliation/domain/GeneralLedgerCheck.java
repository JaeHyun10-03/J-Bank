package com.jbank.support.reconciliation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/**
 * 은행 쪽 기록과 마감의 검사. 셋 다 두 값이 같아야 정상이다.
 *
 * @param debitTotal 기초잔액 뒤 모든 계정의 차변 합
 * @param creditTotal 기초잔액 뒤 모든 계정의 대변 합
 * @param timeDepositBalance 정기예금 계정의 잔액
 * @param activeContractTotal 가입 중인 계약의 합
 * @param closedDepositBalance 마지막 마감의 보통예금 잔액. 마감이 없으면 기초잔액이다.
 * @param closedLedgerTotal 마지막 마감의 시각까지의 고객 원장 합. 다음 마감에 들어갈 늦은 기록은 뺀다.
 * @param pendingLateEntryCount 다음 마감에 들어갈 늦은 기록의 수. 문제가 아니다.
 */
@Embeddable
public record GeneralLedgerCheck(
    @Column(name = "gl_debit_total", precision = 25, scale = 2) BigDecimal debitTotal,
    @Column(name = "gl_credit_total", precision = 25, scale = 2) BigDecimal creditTotal,
    @Column(name = "time_deposit_balance", precision = 25, scale = 2) BigDecimal timeDepositBalance,
    @Column(name = "active_contract_total", precision = 25, scale = 2)
        BigDecimal activeContractTotal,
    @Column(name = "closed_deposit_balance", precision = 25, scale = 2)
        BigDecimal closedDepositBalance,
    @Column(name = "closed_ledger_total", precision = 25, scale = 2) BigDecimal closedLedgerTotal,
    @Column(name = "pending_late_entry_count") Long pendingLateEntryCount) {

  public boolean balanced() {
    return debitTotal.compareTo(creditTotal) == 0;
  }

  public boolean timeDepositMatched() {
    return timeDepositBalance.compareTo(activeContractTotal) == 0;
  }

  public boolean closedDepositMatched() {
    return closedDepositBalance.compareTo(closedLedgerTotal) == 0;
  }

  public boolean hasProblem() {
    return !balanced() || !timeDepositMatched() || !closedDepositMatched();
  }
}
