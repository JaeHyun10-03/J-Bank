package com.jbank.product.domain;

import com.jbank.common.BankDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** 중도해지 금리표의 버전. 계약에 저장하므로 나중에 표를 바꿔도 이미 가입한 계약은 가입할 때의 표를 쓴다. 저장된 값의 이름은 바꾸지 않는다. */
public enum EarlyTerminationRule {
  V1(
      new BigDecimal("0.001"),
      List.of(
          new Tier(0, new BigDecimal("0.4")),
          new Tier(50, new BigDecimal("0.6")),
          new Tier(75, new BigDecimal("0.8"))));

  /**
   * 가입 금리에 곱하는 비율이 달라지는 구간.
   *
   * @param fromPercent 맡긴 날수가 계약 날수의 몇 퍼센트부터인가(포함).
   * @param ratio 가입 금리에 곱하는 비율.
   */
  public record Tier(int fromPercent, BigDecimal ratio) {}

  private final BigDecimal firstMonthRate;
  private final List<Tier> tiers;

  EarlyTerminationRule(BigDecimal firstMonthRate, List<Tier> tiers) {
    this.firstMonthRate = firstMonthRate;
    this.tiers = tiers;
  }

  /** 가입일부터 한 달이 되는 날의 전날까지 쓰는 연이율. 가입 금리가 더 낮으면 가입 금리를 쓴다. */
  public BigDecimal firstMonthRate() {
    return firstMonthRate;
  }

  /** 한 달이 지난 뒤의 구간. 앞선 구간부터 차례로 있다. */
  public List<Tier> tiers() {
    return tiers;
  }

  /** 그날 해지할 때의 연이율. 날짜는 모두 한국 시각의 날짜다. */
  BigDecimal rateOn(
      LocalDate day, OffsetDateTime subscribedAt, LocalDate maturityDay, BigDecimal contractRate) {
    LocalDate subscribedDay = BankDay.of(subscribedAt.toInstant());
    // 한두 달짜리 계약은 한 달 안에 50%를 넘을 수 있다. 한 달이 안 됐으면 비율을 보지 않는다.
    if (day.isBefore(subscribedDay.plusMonths(1))) {
      return contractRate.min(firstMonthRate);
    }
    long heldDays = ChronoUnit.DAYS.between(subscribedDay, day);
    long contractDays = ChronoUnit.DAYS.between(subscribedDay, maturityDay);
    // 나누면 50%의 바로 앞이 반올림될 수 있어 곱해서 비교한다.
    return tiers.stream()
        .filter(tier -> heldDays * 100 >= contractDays * tier.fromPercent())
        .reduce((earlier, later) -> later)
        .orElseThrow()
        .ratio()
        .multiply(contractRate);
  }
}
