package com.jbank.transfer.controller;

/**
 * 고객이 보내는 멱등키의 형식. 시스템이 만드는 키(SUBSCRIBE-·PRINCIPAL-·INTEREST-)와 같은 칸(transactions.idempotency_key)을
 * 쓰므로, 고객 키를 UUID로 제한해야 시스템 키를 미리 차지할 수 없다. 시스템 키는 서비스를 직접 부르므로 이 검사를 거치지 않는다.
 */
public final class IdempotencyKeyFormat {

  public static final String PATTERN =
      "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
  public static final String MESSAGE = "Idempotency-Key 헤더는 UUID 형식이어야 합니다";

  private IdempotencyKeyFormat() {}
}
