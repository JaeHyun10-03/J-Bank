package com.jbank.transfer.dto;

import com.jbank.global.exception.ErrorCode;

/**
 * 예약이체 실행 결과. 거절도 예외가 아니라 값으로 돌려준다 — 예외면 실행 결과를 적는 트랜잭션까지 되돌려진다.
 *
 * @param transactionId 성공한 거래. 거절이면 null
 * @param rejectedBy 거절 이유. 성공이면 null
 */
public record ScheduledExecution(Long transactionId, ErrorCode rejectedBy) {

  public static ScheduledExecution succeeded(Long transactionId) {
    return new ScheduledExecution(transactionId, null);
  }

  public static ScheduledExecution rejected(ErrorCode errorCode) {
    return new ScheduledExecution(null, errorCode);
  }

  public boolean isSucceeded() {
    return transactionId != null;
  }
}
