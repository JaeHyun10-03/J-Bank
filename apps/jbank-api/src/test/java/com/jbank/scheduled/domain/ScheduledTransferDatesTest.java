package com.jbank.scheduled.domain;

import static com.jbank.scheduled.domain.RepeatType.MONTHLY;
import static com.jbank.scheduled.domain.RepeatType.ONCE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.global.exception.ErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ScheduledTransferDatesTest {

  private static final LocalDate TODAY = LocalDate.of(2027, 1, 15);

  @ParameterizedTest
  @CsvSource({"2027-01-16", "2028-01-15"})
  void 시작일은_내일부터_1년_뒤까지다(LocalDate startDate) {
    assertThat(ScheduledTransferDates.firstDueDate(TODAY, ONCE, startDate, null, null))
        .isEqualTo(startDate);
  }

  @ParameterizedTest
  @CsvSource({"2027-01-14", "2027-01-15", "2028-01-16"})
  void 오늘까지와_1년을_넘는_시작일은_거절한다(LocalDate startDate) {
    assertInvalid(ONCE, startDate, null, null);
  }

  @ParameterizedTest
  @CsvSource({
    // 시작일, 지정일, 첫 실행일
    "2027-01-20, 20, 2027-01-20", // 시작일 당일
    "2027-01-20, 25, 2027-01-25",
    "2027-01-20, 19, 2027-02-19", // 시작일 전에는 나가지 않는다
    "2027-01-31, 31, 2027-01-31",
    "2027-02-01, 31, 2027-02-28", // 평년 2월
    "2028-01-10, 31, 2028-01-31",
    "2027-04-30, 31, 2027-04-30" // 30일까지인 달의 말일
  })
  void 매달은_시작일_당일이나_그_뒤_첫_지정일에_시작한다(LocalDate start, int day, LocalDate expected) {
    assertThat(ScheduledTransferDates.firstDueDate(start.minusDays(1), MONTHLY, start, day, null))
        .isEqualTo(expected);
  }

  @Test
  void 말일에_맞춰_당겨져도_다음_달에는_지정일로_돌아온다() {
    assertThat(sequence(LocalDate.of(2027, 1, 31), 31, 4))
        .containsExactly(
            LocalDate.of(2027, 2, 28),
            LocalDate.of(2027, 3, 31),
            LocalDate.of(2027, 4, 30),
            LocalDate.of(2027, 5, 31));
    assertThat(sequence(LocalDate.of(2028, 1, 31), 30, 2)) // 윤년
        .containsExactly(LocalDate.of(2028, 2, 29), LocalDate.of(2028, 3, 30));
  }

  @Test
  void 매달의_지정일은_1일부터_31일이고_한_번은_지정일과_종료일을_받지_않는다() {
    LocalDate start = LocalDate.of(2027, 2, 1);
    assertInvalid(MONTHLY, start, null, null);
    assertInvalid(MONTHLY, start, 0, null);
    assertInvalid(MONTHLY, start, 32, null);
    assertInvalid(ONCE, start, 5, null);
    assertInvalid(ONCE, start, null, LocalDate.of(2027, 3, 1));
  }

  @Test
  void 종료일은_첫_실행일과_같을_수는_있고_빠를_수는_없다() {
    LocalDate start = LocalDate.of(2027, 2, 1);
    LocalDate first = LocalDate.of(2027, 2, 10);
    assertThat(ScheduledTransferDates.firstDueDate(TODAY, MONTHLY, start, 10, first))
        .isEqualTo(first);
    assertInvalid(MONTHLY, start, 10, first.minusDays(1));
  }

  @Test
  void 오늘과_실행_시각은_한국_시간이다() {
    assertThat(ScheduledTransferDates.today(Instant.parse("2027-01-15T14:59:59Z")))
        .isEqualTo(LocalDate.of(2027, 1, 15));
    assertThat(ScheduledTransferDates.today(Instant.parse("2027-01-15T15:00:00Z")))
        .isEqualTo(LocalDate.of(2027, 1, 16));
    assertThat(ScheduledTransferDates.runAt(LocalDate.of(2027, 1, 16)))
        .isEqualTo(Instant.parse("2027-01-16T00:00:00Z"));
  }

  private static List<LocalDate> sequence(LocalDate first, int day, int count) {
    return Stream.iterate(
            ScheduledTransferDates.nextMonthlyDueDate(first, day),
            due -> ScheduledTransferDates.nextMonthlyDueDate(due, day))
        .limit(count)
        .toList();
  }

  private static void assertInvalid(
      RepeatType repeatType, LocalDate start, Integer day, LocalDate end) {
    assertThatThrownBy(
            () -> ScheduledTransferDates.firstDueDate(TODAY, repeatType, start, day, end))
        .isInstanceOfSatisfying(
            ScheduledTransferException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_001_VALIDATION_FAILED));
  }
}
