package com.jbank.admin.service;

import com.jbank.auth.config.OperatorViewer;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.paging.CursorPage;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 개인정보가 든 조회 결과가 나가는 유일한 길. 운영자에게는 열람을 기록한 뒤 그대로 주고, 체험 계정에는 가린 값만 준다. 가리는 방법을 넘기지 않으면 부를 수 없어, 새
 * 조회를 만들 때 빠뜨리지 않는다.
 *
 * <p>조회와 같은 트랜잭션에서 기록하므로, 기록하지 못하면 예외가 나서 자료도 나가지 않는다. 그래서 조회 메서드에는 읽기 전용이 아닌 트랜잭션이 필요하다. 무엇을 몇 건
 * 봤는지만 남기고, 그 자체가 고객의 이름이나 계좌번호인 검색어는 남기지 않는다. 체험 계정은 누구나 쓸 수 있어 기록을 끝없이 늘릴 수 있으므로 남기지 않는다.
 */
@Component
public class PersonalDataAccess {

  private final ApplicationEventPublisher eventPublisher;

  public PersonalDataAccess(ApplicationEventPublisher eventPublisher) {
    this.eventPublisher = eventPublisher;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public <T> T detail(
      OperatorViewer viewer,
      String screen,
      String targetType,
      Long targetId,
      T result,
      UnaryOperator<T> mask) {
    if (viewer.demo()) {
      return mask.apply(result);
    }
    record(viewer, screen, targetType, targetId, 1);
    return result;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public <T> CursorPage<T> list(
      OperatorViewer viewer, String screen, CursorPage<T> page, UnaryOperator<T> mask) {
    return list(viewer, screen, "LIST", screen, page, mask);
  }

  /** 한 대상에 딸린 목록. */
  @Transactional(propagation = Propagation.MANDATORY)
  public <T> CursorPage<T> list(
      OperatorViewer viewer,
      String screen,
      String targetType,
      Object targetId,
      CursorPage<T> page,
      UnaryOperator<T> mask) {
    if (viewer.demo()) {
      return page.map(mask);
    }
    record(viewer, screen, targetType, targetId, page.content().size());
    return page;
  }

  private void record(
      OperatorViewer viewer, String screen, String targetType, Object targetId, int count) {
    eventPublisher.publishEvent(
        AuditEvent.byOperator(
            viewer.operatorId(),
            "PERSONAL_DATA_VIEWED",
            targetType,
            targetId,
            Map.of("screen", screen, "count", count)));
  }
}
