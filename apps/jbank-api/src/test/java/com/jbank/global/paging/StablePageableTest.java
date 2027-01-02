package com.jbank.global.paging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

class StablePageableTest {

  @Test
  void 정렬이_없으면_고유키_오름차순을_쓰고_페이지는_유지한다() {
    Pageable result = StablePageable.of(PageRequest.of(2, 7), "accountId");

    assertThat(result).isEqualTo(PageRequest.of(2, 7, Sort.by("accountId").ascending()));
  }

  @Test
  void 요청한_정렬_뒤에_고유키를_붙인다() {
    Pageable result =
        StablePageable.of(PageRequest.of(0, 20, Sort.by("status").descending()), "accountId");

    assertThat(result.getSort())
        .isEqualTo(Sort.by(Sort.Order.desc("status"), Sort.Order.asc("accountId")));
  }

  @Test
  void 고유키로_이미_정렬했으면_방향을_바꾸지_않는다() {
    Pageable requested = PageRequest.of(0, 20, Sort.by("accountId").descending());

    assertThat(StablePageable.of(requested, "accountId")).isEqualTo(requested);
  }

  @Test
  void 최신순은_고유키_내림차순을_마지막에_붙인다() {
    assertThat(StablePageable.newestFirst(PageRequest.of(1, 5), "transactionId").getSort())
        .isEqualTo(Sort.by(Sort.Order.desc("transactionId")));
    assertThat(
            StablePageable.newestFirst(
                    PageRequest.of(1, 5, Sort.by("amount").ascending()), "transactionId")
                .getSort())
        .isEqualTo(Sort.by(Sort.Order.asc("amount"), Sort.Order.desc("transactionId")));
  }

  @Test
  void 페이지가_없는_요청에도_정렬을_붙인다() {
    Pageable result = StablePageable.of(Pageable.unpaged(), "accountId");

    assertThat(result.isUnpaged()).isTrue();
    assertThat(result.getSort()).isEqualTo(Sort.by("accountId").ascending());
  }
}
