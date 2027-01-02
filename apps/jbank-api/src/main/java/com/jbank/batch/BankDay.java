package com.jbank.batch;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 배치 기준일의 경계. 기준일은 한국 시각의 하루다. 운영 컨테이너의 시간대는 UTC라 서버 시간대를 쓰면 하루가 09:00부터 다음 날 09:00까지로 어긋난다. */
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
}
