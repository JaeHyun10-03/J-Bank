package com.jbank.support.fds.service;

import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.paging.KeysetPredicates;
import com.jbank.support.fds.domain.SuspiciousTransaction;
import com.jbank.support.fds.dto.SuspiciousTransactionSearch;
import com.jbank.support.fds.repository.SuspiciousTransactionRepository;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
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

  @Transactional(readOnly = true)
  public CursorPage<SuspiciousTransaction> search(
      SuspiciousTransactionSearch search, String cursor, int size) {
    KeysetPredicates.requireOrdered(search.from(), search.to());
    List<SuspiciousTransaction> rows =
        suspiciousTransactionRepository.findBy(
            specification(search, Cursor.parseTimed(cursor)),
            query -> query.sortBy(KeysetPredicates.newestFirst(TIME, ID)).limit(size + 1).all());
    return CursorPage.of(
        rows,
        size,
        row -> new Cursor(row.getDetectedAt(), row.getSuspiciousTransactionId()),
        Function.identity());
  }

  private static Specification<SuspiciousTransaction> specification(
      SuspiciousTransactionSearch search, Cursor cursor) {
    return (root, query, cb) -> {
      List<Predicate> predicates = new ArrayList<>();
      if (search.ruleType() != null) {
        predicates.add(cb.equal(root.get("ruleType"), search.ruleType()));
      }
      if (search.status() != null) {
        predicates.add(cb.equal(root.get("caseStatus"), search.status()));
      }
      KeysetPredicates.add(predicates, root, cb, TIME, ID, search.from(), search.to(), cursor);
      return cb.and(predicates.toArray(new Predicate[0]));
    };
  }
}
