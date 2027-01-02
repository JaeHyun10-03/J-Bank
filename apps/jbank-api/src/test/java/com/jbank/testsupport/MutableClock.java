package com.jbank.testsupport;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** 시험이 시각을 정하는 시계. 여러 스레드가 함께 읽는다. */
public class MutableClock extends Clock {

  private static final ZoneId KST = ZoneId.of("Asia/Seoul");

  private volatile Instant now = Instant.EPOCH;

  /** 한국 시간으로 맞춘다. 예: {@code setKst("2027-03-02T10:00")} */
  public void setKst(String localDateTime) {
    this.now = LocalDateTime.parse(localDateTime).atZone(KST).toInstant();
  }

  public void advance(Duration duration) {
    this.now = now.plus(duration);
  }

  @Override
  public Instant instant() {
    return now;
  }

  @Override
  public ZoneId getZone() {
    return KST;
  }

  @Override
  public Clock withZone(ZoneId zone) {
    throw new UnsupportedOperationException();
  }
}
