package com.jbank.common.event;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 감사로그에 한 건을 남기는 이벤트. common은 도메인을 의존하지 않아 행위자 종류를 감사로그의 ActorType 이름으로 담는다.
 *
 * <p>같은 트랜잭션에서 바로 저장되므로, 기록에 실패하면 발행한 업무도 되돌려진다. detail에는 번호·금액·상태만 넣는다. 이름·연락처·비밀번호·검색어는 넣지 않는다.
 */
public record AuditEvent(
    String eventType,
    String actorType,
    String actorId,
    String targetType,
    String targetId,
    Map<String, Object> detail,
    OffsetDateTime occurredAt) {

  public static AuditEvent byCustomer(
      Long customerId,
      String eventType,
      String targetType,
      Object targetId,
      Map<String, Object> detail) {
    return of("CUSTOMER", String.valueOf(customerId), eventType, targetType, targetId, detail);
  }

  public static AuditEvent byOperator(
      Long operatorId,
      String eventType,
      String targetType,
      Object targetId,
      Map<String, Object> detail) {
    return of("OPERATOR", String.valueOf(operatorId), eventType, targetType, targetId, detail);
  }

  public static AuditEvent bySystem(
      String eventType, String targetType, Object targetId, Map<String, Object> detail) {
    return of("SYSTEM", null, eventType, targetType, targetId, detail);
  }

  private static AuditEvent of(
      String actorType,
      String actorId,
      String eventType,
      String targetType,
      Object targetId,
      Map<String, Object> detail) {
    return new AuditEvent(
        eventType,
        actorType,
        actorId,
        targetType,
        String.valueOf(targetId),
        detail,
        OffsetDateTime.now());
  }
}
