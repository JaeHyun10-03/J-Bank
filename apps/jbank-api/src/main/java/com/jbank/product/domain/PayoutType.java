package com.jbank.product.domain;

/** 계약의 돈을 돌려준 이유. 저장된 값의 이름은 바꾸지 않는다. */
public enum PayoutType {
  /** 만기 배치가 가입 계좌에 지급했다. */
  MATURITY,
  /** 고객이 만기 전에 해지했다. */
  EARLY_TERMINATION,
  /** 가입 계좌가 해지됐거나 예전 결함으로 받지 못한 돈을 고객이 고른 계좌에 지급했다. */
  UNPAID
}
