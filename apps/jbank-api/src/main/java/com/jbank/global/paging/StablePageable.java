package com.jbank.global.paging;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * 목록 조회의 순서를 고유 키로 고정한다.
 *
 * <p>ORDER BY가 없으면 PostgreSQL은 행의 물리 위치나 실행계획에 따라 순서를 바꿔 돌려준다. UPDATE는 새 행 버전을 뒤에 쓰므로 거래만 일어나도 순서가
 * 바뀌고, 페이지를 넘기는 사이에 중복·누락이 생긴다. 요청한 정렬의 값이 같은 행끼리도 마찬가지라 항상 고유 키를 마지막 기준으로 붙인다.
 */
public final class StablePageable {

  private StablePageable() {}

  /**
   * @param uniqueProperty 엔티티의 고유 키 속성 이름. 클라이언트가 이미 이 속성으로 정렬했으면 그 방향을 그대로 둔다.
   */
  public static Pageable of(Pageable pageable, String uniqueProperty) {
    return append(pageable, Sort.Order.asc(uniqueProperty));
  }

  /** 거래내역처럼 최신 것을 먼저 보여주는 목록용. 고유 키가 생성 순서대로 커질 때만 쓴다. */
  public static Pageable newestFirst(Pageable pageable, String uniqueProperty) {
    return append(pageable, Sort.Order.desc(uniqueProperty));
  }

  private static Pageable append(Pageable pageable, Sort.Order uniqueOrder) {
    Sort requested = pageable.getSort();
    if (requested.getOrderFor(uniqueOrder.getProperty()) != null) {
      return pageable;
    }
    Sort stable = requested.and(Sort.by(uniqueOrder));
    return pageable.isUnpaged()
        ? Pageable.unpaged(stable)
        : PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), stable);
  }
}
