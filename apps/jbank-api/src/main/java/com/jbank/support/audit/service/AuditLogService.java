package com.jbank.support.audit.service;

import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.paging.KeysetPredicates;
import com.jbank.support.audit.domain.AuditLog;
import com.jbank.support.audit.dto.AuditLogResponse;
import com.jbank.support.audit.dto.AuditLogSearch;
import com.jbank.support.audit.repository.AuditLogRepository;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogService {

  private static final String TIME = "occurredAt";
  private static final String ID = "logId";
  private static final Duration DEFAULT_PERIOD = Duration.ofDays(7);
  private static final Duration MAX_PERIOD = Duration.ofDays(92);

  private final AuditLogRepository auditLogRepository;
  private final Clock clock;

  public AuditLogService(AuditLogRepository auditLogRepository, Clock clock) {
    this.auditLogRepository = auditLogRepository;
    this.clock = clock;
  }

  /** 거래마다 쌓이는 표라 기간을 반드시 좁힌다. 시작을 생략하면 끝(생략하면 지금)에서 7일 전부터다. */
  @Transactional(readOnly = true)
  public CursorPage<AuditLogResponse> search(AuditLogSearch search, String cursor, int size) {
    OffsetDateTime end = search.to() == null ? OffsetDateTime.now(clock) : search.to();
    OffsetDateTime start = search.from() == null ? end.minus(DEFAULT_PERIOD) : search.from();
    // 생략한 끝을 채운 다음 비교한다. 시작만 미래로 주면 빈 목록이 아니라 400이다.
    KeysetPredicates.requireOrdered(start, end);
    if (Duration.between(start, end).compareTo(MAX_PERIOD) > 0) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED,
          "감사로그는 한 번에 " + MAX_PERIOD.toDays() + "일까지 조회할 수 있습니다");
    }

    List<AuditLog> rows =
        auditLogRepository.findBy(
            specification(search, start, Cursor.parseTimed(cursor)),
            query -> query.sortBy(KeysetPredicates.newestFirst(TIME, ID)).limit(size + 1).all());
    return CursorPage.of(
        rows, size, log -> new Cursor(log.getOccurredAt(), log.getLogId()), AuditLogResponse::from);
  }

  private static Specification<AuditLog> specification(
      AuditLogSearch search, OffsetDateTime start, Cursor cursor) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      addEqual(predicates, "eventType", search.eventType(), root, cb);
      addEqual(predicates, "actorType", search.actorType(), root, cb);
      addEqual(predicates, "actorId", search.actorId(), root, cb);
      addEqual(predicates, "targetType", search.targetType(), root, cb);
      addEqual(predicates, "targetId", search.targetId(), root, cb);
      addEqual(predicates, "requestId", search.requestId(), root, cb);
      KeysetPredicates.add(predicates, root, cb, TIME, ID, start, search.to(), cursor);
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static void addEqual(
      List<Predicate> predicates,
      String property,
      Object value,
      Root<AuditLog> root,
      CriteriaBuilder cb) {
    if (value != null) {
      predicates.add(cb.equal(root.get(property), value));
    }
  }
}
