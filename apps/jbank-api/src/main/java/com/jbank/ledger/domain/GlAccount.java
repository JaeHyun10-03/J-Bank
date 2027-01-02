package com.jbank.ledger.domain;

/** 은행의 계정. 고객 계좌의 원장(보통예금)과 그 상대가 되는 계정을 함께 이룬다(docs/adr/0021). */
public enum GlAccount {
  /** 은행이 가진 현금. */
  CASH(EntryType.DEBIT),
  /** 고객 계좌 잔액의 합. 기록은 고객 원장({@link LedgerEntry})에 있다. */
  DEMAND_DEPOSIT(EntryType.CREDIT),
  /** 보낸 계좌에서 빠졌지만 받는 계좌에 아직 들어가지 않은 이체 금액(ADR 0012). 기록하지 않고 계산한다. */
  TRANSFER_CLEARING(EntryType.CREDIT),
  /** 가입 중인 상품의 원금. */
  TIME_DEPOSIT(EntryType.CREDIT),
  /** 고객의 이자에서 떼어 세무서에 낼 때까지 맡아 둔 세금. 소득세와 지방소득세의 구분은 지급 기록에 있다. */
  WITHHOLDING_TAX(EntryType.CREDIT),
  /** 고객에게 지급한 이자. 세금을 떼기 전의 금액이다. */
  INTEREST_EXPENSE(EntryType.DEBIT),
  /** 예전 만기 배치가 이자만 주고 끝낸 계약의 원금. 기초잔액에서 시작해 고객이 받아 갈 때 준다. */
  UNPAID_PRINCIPAL(EntryType.CREDIT),
  /** 회계를 적용하기 전까지의 손익. 기초잔액에만 있다. */
  RETAINED_EARNINGS(EntryType.CREDIT),
  /** 기초잔액을 만들 때 원인을 모른 차액. 정상이면 0원이다. */
  SUSPENSE(EntryType.CREDIT);

  private final EntryType increasesOn;

  GlAccount(EntryType increasesOn) {
    this.increasesOn = increasesOn;
  }

  /** 잔액이 늘어나는 쪽. 잔액은 이쪽을 양수로 적는다. */
  public EntryType increasesOn() {
    return increasesOn;
  }
}
