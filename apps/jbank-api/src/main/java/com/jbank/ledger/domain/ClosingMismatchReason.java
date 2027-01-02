package com.jbank.ledger.domain;

/** 거래가 어긋난 이유. 이체가 아닌 거래는 고객 원장과 은행 쪽 기록을, 이체는 차변·입금 대기·대변을 맞춰 본다. */
public enum ClosingMismatchReason {
  MISSING_BANK_ENTRY,
  MISSING_CUSTOMER_ENTRY,
  /** 금액·시각·계정·차대변 중 하나가 고객 원장과 맞지 않는다. */
  DIFFERENT_BANK_ENTRY,
  /** 예수금 줄이 지급 기록의 세금과 맞지 않는다. 줄이 없거나, 있으면 안 되는 거래에 붙은 경우를 포함한다. */
  DIFFERENT_WITHHOLDING_TAX,
  DUPLICATE_CUSTOMER_ENTRY,
  TRANSFER_HAS_BANK_ENTRY,
  TRANSFER_WITHOUT_DEBIT,
  TRANSFER_WITHOUT_PENDING_CREDIT,
  TRANSFER_DIFFERENT_AMOUNT,
  /** 반영했다고 표시했는데 받는 계좌의 원장이 없다. */
  TRANSFER_WITHOUT_CREDIT,
  /** 받는 계좌의 원장은 있는데 반영했다는 표시가 없다. */
  TRANSFER_CREDIT_NOT_MARKED,
  TRANSFER_DUPLICATE_ENTRY
}
