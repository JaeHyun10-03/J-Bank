package com.jbank.admin.service;

import com.jbank.common.event.AuditEvent;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자가 개인정보를 본 사실을 감사로그에 남긴다. 조회와 같은 트랜잭션에서 저장하므로, 기록하지 못하면 예외가 나서 자료도 나가지 않는다. 그래서 조회 메서드에는 읽기 전용이
 * 아닌 트랜잭션이 필요하다.
 *
 * <p>무엇을 몇 건 봤는지만 남긴다. 검색어는 그 자체가 고객의 이름이나 계좌번호라 남기지 않는다.
 */
@Component
public class PersonalDataAccess {

  private final ApplicationEventPublisher eventPublisher;

  public PersonalDataAccess(ApplicationEventPublisher eventPublisher) {
    this.eventPublisher = eventPublisher;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void recordDetail(
      Long operatorId, String screen, String targetType, Long targetId, int count) {
    record(operatorId, screen, targetType, targetId, count);
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void recordList(Long operatorId, String screen, int count) {
    record(operatorId, screen, "LIST", screen, count);
  }

  private void record(
      Long operatorId, String screen, String targetType, Object targetId, int count) {
    eventPublisher.publishEvent(
        AuditEvent.byOperator(
            operatorId,
            "PERSONAL_DATA_VIEWED",
            targetType,
            targetId,
            Map.of("screen", screen, "count", count)));
  }
}
