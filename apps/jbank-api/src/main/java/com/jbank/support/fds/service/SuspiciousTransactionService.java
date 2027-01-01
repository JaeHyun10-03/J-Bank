package com.jbank.support.fds.service;

import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.paging.KeysetPredicates;
import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.domain.SuspiciousTransaction;
import com.jbank.support.fds.dto.SuspiciousTransactionResponse;
import com.jbank.support.fds.repository.SuspiciousTransactionRepository;
import jakarta.persistence.criteria.Predicate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuspiciousTransactionService {

  private static final String TIME = "detectedAt";
  private static final String ID = "suspiciousTransactionId";

  private final SuspiciousTransactionRepository suspiciousTransactionRepository;

  public SuspiciousTransactionService(
      SuspiciousTransactionRepository suspiciousTransactionRepository) {
    this.suspiciousTransactionRepository = suspiciousTransactionRepository;
  }

  /** 오래된 미확인 건이 숨지 않도록 기간을 생략하면 전체를 본다. */
  @Transactional(readOnly = true)
  public CursorPage<SuspiciousTransactionResponse> search(
      FdsRuleType ruleType, OffsetDateTime from, OffsetDateTime to, String cursor, int size) {
    KeysetPredicates.requireOrdered(from, to);
    List<SuspiciousTransaction> rows =
        suspiciousTransactionRepository.findBy(
            specification(ruleType, from, to, Cursor.parseTimed(cursor)),
            query -> query.sortBy(KeysetPredicates.newestFirst(TIME, ID)).limit(size + 1).all());
    return CursorPage.of(
        rows,
        size,
        row -> new Cursor(row.getDetectedAt(), row.getSuspiciousTransactionId()),
        SuspiciousTransactionService::toResponse);
  }

  private static Specification<SuspiciousTransaction> specification(
      FdsRuleType ruleType, OffsetDateTime from, OffsetDateTime to, Cursor cursor) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (ruleType != null) {
        predicates.add(cb.equal(root.get("ruleType"), ruleType));
      }
      KeysetPredicates.add(predicates, root, cb, TIME, ID, from, to, cursor);
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }

  private static SuspiciousTransactionResponse toResponse(SuspiciousTransaction entity) {
    return new SuspiciousTransactionResponse(
        String.valueOf(entity.getSuspiciousTransactionId()),
        String.valueOf(entity.getTransactionId()),
        String.valueOf(entity.getAccountId()),
        entity.getRuleType(),
        entity.getAmount(),
        entity.getDetail(),
        entity.getDetectedAt());
  }
}
