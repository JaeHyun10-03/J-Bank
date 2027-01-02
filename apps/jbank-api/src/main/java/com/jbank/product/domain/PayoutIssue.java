package com.jbank.product.domain;

/** 계약의 돈을 정해진 때에 돌려주지 못하는 이유. */
public enum PayoutIssue {
  /** 가입금이 계좌에서 빠지지 않은 계약이라 지급하지 않는다. 운영자가 확인해야 한다. */
  ON_HOLD,
  /** 만기가 지났지만 받지 못했다. 고객이 받을 계좌를 고르면 지급한다. */
  UNPAID
}
