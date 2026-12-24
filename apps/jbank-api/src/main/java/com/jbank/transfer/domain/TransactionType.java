package com.jbank.transfer.domain;

public enum TransactionType {
  DEPOSIT,
  WITHDRAWAL,
  TRANSFER,
  INTEREST,
  // 예적금 만기에 원금을 가입 계좌로 돌려주는 거래. 이 값이 저장된 뒤에는 이 값을 모르는 이전 버전으로 되돌릴 수 없다.
  MATURITY_PRINCIPAL
}
