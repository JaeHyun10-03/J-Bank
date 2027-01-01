package com.jbank.support.fds.dto;

import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import java.time.OffsetDateTime;

/** 이상거래 목록의 조건. 모두 선택이다. 오래된 미확인 건이 숨지 않도록 기간을 생략하면 전체를 본다. */
public record SuspiciousTransactionSearch(
    FdsRuleType ruleType, SuspiciousCaseStatus status, OffsetDateTime from, OffsetDateTime to) {}
