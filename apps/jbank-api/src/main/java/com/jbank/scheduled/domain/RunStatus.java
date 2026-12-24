package com.jbank.scheduled.domain;

public enum RunStatus {
  /** 이번 시도는 실패했고 당일에 다시 시도한다. */
  RETRYING,
  SUCCEEDED,
  FAILED,
  /** 재시도를 기다리는 동안 고객이 예약을 취소했다. */
  CANCELLED
}
