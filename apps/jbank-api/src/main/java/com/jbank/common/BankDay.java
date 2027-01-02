package com.jbank.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 은행의 하루. 기준일은 한국 시각의 하루다. 운영 컨테이너의 시간대는 UTC라 서버 시간대를 쓰면 하루가 09:00부터 다음 날 09:00까지로 어긋난다. */
public final class BankDay {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  private BankDay() {}

  /** 기준일의 첫 순간(포함). 하루의 끝은 다음 날의 첫 순간(제외)으로 구한다. */
  public static OffsetDateTime startOf(LocalDate day) {
    return day.atStartOfDay(KST).toOffsetDateTime();
  }

  /** 그 순간이 속한 기준일. */
  public static LocalDate of(Instant instant) {
    return LocalDate.ofInstant(instant, KST);
  }

  /**
   * 한국 시각의 날짜에 개월 수를 더한다. 서버 시간대로 더하면 3월 1일 08:00(UTC로는 2월 말일)의 한 달 뒤가 3월 29일이 된다. 오프셋은 받은 값을 그대로
   * 둔다.
   */
  public static OffsetDateTime plusMonths(OffsetDateTime at, long months) {
    return at.atZoneSameInstant(KST)
        .plusMonths(months)
        .toOffsetDateTime()
        .withOffsetSameInstant(at.getOffset());
  }
}
