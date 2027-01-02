package com.jbank.account.domain;

public enum ReleaseRequestStatus {
  PENDING,
  APPROVED,
  REJECTED,
  /** 요청자가 취소했거나, 계좌 상태가 바뀌어 저절로 닫혔다. */
  CANCELLED
}
