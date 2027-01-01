package com.jbank.common.event;

import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 계좌 상태 변경 이벤트. common은 어떤 도메인 패키지도 의존하지 않아야 해서(폴더구조 4.1절) 상태값은 도메인 enum이 아니라 name()으로 직렬화한 문자열로
 * 담는다. 행위자 종류(actorType)도 같은 이유로 감사로그의 ActorType 이름을 문자열로 담는다.
 *
 * @param context 감사로그에 함께 남길 사유나 해제 요청 번호. 없으면 빈 맵
 */
public record AccountStatusChangedEvent(
    Long accountId,
    String previousStatus,
    String newStatus,
    String actorType,
    String actorId,
    Map<String, Object> context,
    OffsetDateTime occurredAt) {}
