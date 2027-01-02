package com.jbank.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BankDayTest {

  // 운영 서버의 시간대는 UTC다. 3월 1일 08:00은 UTC로 2월 28일이라 UTC로 더하면 3월 29일이 된다.
  @ParameterizedTest
  @CsvSource({
    "2026-02-28T23:00:00Z, 1, 2026-03-31T23:00:00Z", // 3월 1일 08:00 → 4월 1일 08:00
    "2026-01-30T15:00:00Z, 1, 2026-02-27T15:00:00Z", // 1월 31일 00:00 → 2월 28일 00:00
    "2026-03-01T14:59:59Z, 12, 2027-03-01T14:59:59Z", // 3월 1일 23:59:59 → 다음 해 같은 날
    "2028-02-29T00:00:00+09:00, 12, 2029-02-28T00:00:00+09:00"
  })
  void 개월_수는_한국_시각의_날짜에_더하고_오프셋은_그대로_둔다(OffsetDateTime at, long months, OffsetDateTime expected) {
    assertThat(BankDay.plusMonths(at, months)).isEqualTo(expected);
    assertThat(BankDay.plusMonths(at, months).getOffset()).isEqualTo(at.getOffset());
  }

  @Test
  void 기준일은_한국_시각의_자정에_바뀐다() {
    assertThat(BankDay.of(Instant.parse("2026-03-01T14:59:59Z")))
        .isEqualTo(LocalDate.of(2026, 3, 1));
    assertThat(BankDay.of(Instant.parse("2026-03-01T15:00:00Z")))
        .isEqualTo(LocalDate.of(2026, 3, 2));
  }
}
