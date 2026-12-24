package com.jbank.scheduled.domain;

import com.jbank.global.exception.ErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;

/** 예약이체의 날짜 규칙. 날짜는 모두 한국 시간 기준이다. 서버와 DB의 시간대 설정에 기대지 않는다. */
public final class ScheduledTransferDates {

  public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  public static final LocalTime RUN_TIME = LocalTime.of(9, 0);

  private ScheduledTransferDates() {}

  public static LocalDate today(Instant now) {
    return now.atZone(ZONE).toLocalDate();
  }

  public static Instant runAt(LocalDate dueDate) {
    return dueDate.atTime(RUN_TIME).atZone(ZONE).toInstant();
  }

  /** 입력을 검사하고 첫 실행일을 정한다. 시작일은 내일부터 1년 안이고, 한 번도 실행되지 않을 등록은 거절한다. */
  public static LocalDate firstDueDate(
      LocalDate today,
      RepeatType repeatType,
      LocalDate startDate,
      Integer dayOfMonth,
      LocalDate endDate) {
    if (!startDate.isAfter(today) || startDate.isAfter(today.plusYears(1))) {
      throw invalid("시작일은 내일부터 1년 안에서 골라주세요");
    }
    if (repeatType == RepeatType.ONCE) {
      if (dayOfMonth != null || endDate != null) {
        throw invalid("한 번 보내는 예약에는 반복일과 종료일을 넣을 수 없습니다");
      }
      return startDate;
    }
    if (dayOfMonth == null || dayOfMonth < 1 || dayOfMonth > 31) {
      throw invalid("매달 보낼 날짜를 1일부터 31일 사이에서 골라주세요");
    }
    LocalDate first = dueDateIn(YearMonth.from(startDate), dayOfMonth);
    if (first.isBefore(startDate)) {
      first = nextMonthlyDueDate(first, dayOfMonth);
    }
    if (endDate != null && endDate.isBefore(first)) {
      throw invalid("종료일이 첫 실행일보다 빠릅니다");
    }
    return first;
  }

  /** 다음 달의 실행일. 직전 실행일이 아니라 지정일로 계산해야 2월 말일 뒤에 다시 31일로 돌아온다. */
  public static LocalDate nextMonthlyDueDate(LocalDate dueDate, int dayOfMonth) {
    return dueDateIn(YearMonth.from(dueDate).plusMonths(1), dayOfMonth);
  }

  // 그 달에 없는 날이면 말일이다.
  private static LocalDate dueDateIn(YearMonth month, int dayOfMonth) {
    return month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
  }

  private static ScheduledTransferException invalid(String message) {
    return new ScheduledTransferException(ErrorCode.COMMON_001_VALIDATION_FAILED, message);
  }
}
