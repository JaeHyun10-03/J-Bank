package com.jbank.global.paging;

import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.domain.Sort;

/** 시각과 번호의 내림차순(최신순)으로 이어 받는 목록의 조건과 정렬. */
public final class KeysetPredicates {

  private KeysetPredicates() {}

  public static Sort newestFirst(String timeProperty, String idProperty) {
    return Sort.by(Sort.Order.desc(timeProperty), Sort.Order.desc(idProperty));
  }

  /** 기간 조건과 커서 조건을 더한다. null인 값은 조건으로 쓰지 않는다. */
  public static void add(
      List<Predicate> predicates,
      Root<?> root,
      CriteriaBuilder cb,
      String timeProperty,
      String idProperty,
      OffsetDateTime from,
      OffsetDateTime to,
      Cursor cursor) {
    if (from != null) {
      predicates.add(cb.greaterThanOrEqualTo(root.get(timeProperty), from));
    }
    if (to != null) {
      predicates.add(cb.lessThanOrEqualTo(root.get(timeProperty), to));
    }
    if (cursor != null) {
      // "시각이 이르거나, 같으면 번호가 작다"만 쓰면 OR라서 인덱스의 시작 위치를 정하지 못한다. 앞의 조건이
      // 그 위치를 정하고, 뒤의 조건은 시각이 같은 몇 행만 거른다.
      predicates.add(cb.lessThanOrEqualTo(root.get(timeProperty), cursor.at()));
      predicates.add(
          cb.or(
              cb.lessThan(root.get(timeProperty), cursor.at()),
              cb.lessThan(root.get(idProperty), cursor.id())));
    }
  }

  public static void requireOrdered(OffsetDateTime from, OffsetDateTime to) {
    if (from != null && to != null && from.isAfter(to)) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "조회 시작이 끝보다 늦습니다. 기간을 확인해주세요");
    }
  }
}
