package com.jbank.scheduled.domain;

public enum ScheduledTransferStatus {
  /** 고액이라 인증번호 확인을 기다린다. 실행되지 않는다. */
  PENDING_OTP,
  ACTIVE,
  /** 더 실행할 회차가 없다. 회차의 성공·실패는 실행 결과에서 본다. */
  COMPLETED,
  CANCELLED
}
