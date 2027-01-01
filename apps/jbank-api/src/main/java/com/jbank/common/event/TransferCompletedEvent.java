package com.jbank.common.event;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 행위자 종류(actorType)는 감사로그의 ActorType 이름이다. 예약 실행처럼 사람이 없으면 SYSTEM이고 actorId는 비어 있다. */
public record TransferCompletedEvent(
    Long transactionId,
    Long fromAccountId,
    Long toAccountId,
    BigDecimal amount,
    String actorType,
    String actorId,
    OffsetDateTime occurredAt) {}
