package com.jbank.ledger.domain;

/** 하루를 마감하지 못한 이유. */
public enum ClosingBlockReason {
  /** 어긋난 거래가 있다. */
  MISMATCHED_ENTRIES,
  /** 거래마다의 규칙은 모두 지켰는데 모든 계정의 차변 합과 대변 합이 다르다. */
  UNBALANCED,
  /** 앞선 마감을 다시 더한 값이 저장한 값과 다르다. 마감한 장부가 바뀌었거나 백업에서 복원한 DB다. */
  CLOSED_PERIOD_CHANGED
}
