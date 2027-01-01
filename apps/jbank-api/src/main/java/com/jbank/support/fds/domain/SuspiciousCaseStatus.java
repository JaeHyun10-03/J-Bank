package com.jbank.support.fds.domain;

/** 이상거래의 처리 상태. 미확인 → 확인 중 → 정상 또는 의심 확정으로만 바뀐다. */
public enum SuspiciousCaseStatus {
  OPEN,
  INVESTIGATING,
  /** 확인해 보니 정상 거래였다. */
  CLEARED,
  /** 의심이 사실로 보인다. 계좌를 자동으로 막지는 않는다. */
  CONFIRMED;

  public boolean isConclusion() {
    return this == CLEARED || this == CONFIRMED;
  }
}
