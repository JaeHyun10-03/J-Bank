package com.jbank.auth.service;

import com.jbank.common.event.AuditEvent;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 로그인 결과를 감사로그에 남긴다. 로그인은 기록보다 중요하므로 저장에 실패해도 막지 않고 오류 로그만 남긴다.
 *
 * <p>DB 커넥션을 쥔 채 부르면 안 된다. 커넥션 하나를 쥐고 또 하나를 기다리는 로그인이 풀 크기만큼 몰리면 모두 멈춘다.
 *
 * <p>없는 로그인ID의 실패는 부르는 쪽에서 넘기지 않는다. 아이디 칸에 비밀번호를 잘못 넣는 일이 있어 입력값을 남길 수 없고, 아무나 기록을 늘릴 수 있기 때문이다.
 */
@Component
class LoginAuditor {

  private static final Logger log = LoggerFactory.getLogger(LoginAuditor.class);

  private final ApplicationEventPublisher eventPublisher;

  LoginAuditor(ApplicationEventPublisher eventPublisher) {
    this.eventPublisher = eventPublisher;
  }

  void succeeded(LoginAttemptService.Subject subject, Long id) {
    record(
        subject == LoginAttemptService.Subject.CUSTOMER
            ? AuditEvent.byCustomer(id, "LOGIN_SUCCEEDED", subject.name(), id, Map.of())
            : AuditEvent.byOperator(id, "LOGIN_SUCCEEDED", subject.name(), id, Map.of()));
  }

  /**
   * @param failureCount 이번 실패까지 센 횟수. 잠금을 일으킨 실패는 잠금 한 건으로 남기고, 잠긴 뒤의 시도는 남기지 않는다. 동시에 실패해도 횟수는 겹치지
   *     않으므로 잠금 주기마다 5건을 넘지 않는다.
   */
  void failed(LoginAttemptService.Subject subject, Long id, long failureCount) {
    if (failureCount > LoginAttemptService.MAX_ATTEMPTS) {
      return;
    }
    record(
        AuditEvent.bySystem(
            failureCount == LoginAttemptService.MAX_ATTEMPTS ? "LOGIN_LOCKED" : "LOGIN_FAILED",
            subject.name(),
            id,
            Map.of("failureCount", failureCount)));
  }

  private void record(AuditEvent event) {
    try {
      eventPublisher.publishEvent(event);
    } catch (RuntimeException e) {
      log.error(
          "로그인 감사 기록 실패: eventType={}, targetType={}, targetId={}",
          event.eventType(),
          event.targetType(),
          event.targetId(),
          e);
    }
  }
}
