package com.jbank.support.audit.dto;

import com.jbank.support.audit.domain.ActorType;
import java.time.OffsetDateTime;

/** 감사로그 검색 조건. null인 조건은 쓰지 않는다. */
public record AuditLogSearch(
    String eventType,
    ActorType actorType,
    String actorId,
    String targetType,
    String targetId,
    String requestId,
    OffsetDateTime from,
    OffsetDateTime to) {}
