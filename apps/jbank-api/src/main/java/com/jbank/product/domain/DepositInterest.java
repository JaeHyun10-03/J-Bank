package com.jbank.product.domain;

import com.jbank.common.BankDay;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;

/**
 * 한 계약의 이자와 거기서 뗄 세금(docs/adr/0022). 단리이고 원 미만을 버린다. 소득세와 지방소득세는 따로 계산해 각각 10원 미만을 버린다.
 *
 * @param appliedRate 이자를 계산한 연이율.
 * @param heldDays 맡긴 날수. 한국 시각의 날짜로 센다.
 * @param gross 세금을 떼기 전의 이자.
 */
public record DepositInterest(
    BigDecimal appliedRate,
    int heldDays,
    BigDecimal gross,
    BigDecimal incomeTax,
    BigDecimal localIncomeTax) {

  private static final BigDecimal INCOME_TAX_RATE = new BigDecimal("0.14");
  private static final BigDecimal LOCAL_INCOME_TAX_RATE = new BigDecimal("0.014");
  private static final BigDecimal MONTHS_PER_YEAR = BigDecimal.valueOf(12);
  private static final BigDecimal DAYS_PER_YEAR = BigDecimal.valueOf(365);

  /** 이자에서 떼는 세금의 비율. 화면에 알려 주는 값이고 계산은 두 세금을 따로 한다. */
  public static final BigDecimal TOTAL_TAX_RATE = INCOME_TAX_RATE.add(LOCAL_INCOME_TAX_RATE);

  /** 저장하는 자릿수로 맞춘다. 그래야 방금 계산한 값과 나중에 DB에서 읽은 값이 같은 응답이 된다. 금액은 이미 원 단위라 반올림되지 않는다. */
  public DepositInterest {
    appliedRate = appliedRate.setScale(6, RoundingMode.UNNECESSARY);
    gross = gross.setScale(2, RoundingMode.UNNECESSARY);
    incomeTax = incomeTax.setScale(2, RoundingMode.UNNECESSARY);
    localIncomeTax = localIncomeTax.setScale(2, RoundingMode.UNNECESSARY);
  }

  /** 만기까지 맡긴 이자. 날수가 아니라 가입 기간의 개월 수로 계산한다. 늦게 지급해도 만기 뒤의 이자는 없다. */
  public static DepositInterest atMaturity(ProductContract contract, ContractTerms terms) {
    BigDecimal gross =
        contract
            .getSubscriptionAmount()
            .multiply(terms.interestRate())
            .multiply(BigDecimal.valueOf(terms.contractPeriodMonths()))
            // 반올림한 중간값을 만들지 않고 나누면서 바로 버린다.
            .divide(MONTHS_PER_YEAR, 0, RoundingMode.DOWN);
    return of(terms.interestRate(), contractDays(contract), gross);
  }

  /** 만기 전에 해지할 때의 이자. 가입 기간에 따라 낮춘 금리로 맡긴 날수만큼 계산한다. */
  public static DepositInterest atTermination(
      ProductContract contract, ContractTerms terms, LocalDate day) {
    LocalDate maturityDay = dateOf(contract.getMaturityAt());
    BigDecimal rate =
        terms
            .earlyTerminationRule()
            .rateOn(day, contract.getSubscribedAt(), maturityDay, terms.interestRate());
    int heldDays = days(dateOf(contract.getSubscribedAt()), day);
    BigDecimal gross =
        contract
            .getSubscriptionAmount()
            .multiply(rate)
            .multiply(BigDecimal.valueOf(heldDays))
            .divide(DAYS_PER_YEAR, 0, RoundingMode.DOWN);
    return of(rate, heldDays, gross);
  }

  private static DepositInterest of(BigDecimal appliedRate, int heldDays, BigDecimal gross) {
    return new DepositInterest(
        appliedRate,
        heldDays,
        gross,
        tax(gross, INCOME_TAX_RATE),
        tax(gross, LOCAL_INCOME_TAX_RATE));
  }

  private static BigDecimal tax(BigDecimal gross, BigDecimal rate) {
    return gross
        .multiply(rate)
        .divide(BigDecimal.TEN, 0, RoundingMode.DOWN)
        .multiply(BigDecimal.TEN);
  }

  private static int contractDays(ProductContract contract) {
    return days(dateOf(contract.getSubscribedAt()), dateOf(contract.getMaturityAt()));
  }

  private static int days(LocalDate from, LocalDate to) {
    return Math.toIntExact(ChronoUnit.DAYS.between(from, to));
  }

  private static LocalDate dateOf(OffsetDateTime at) {
    return BankDay.of(at.toInstant());
  }

  public BigDecimal totalTax() {
    return incomeTax.add(localIncomeTax);
  }

  /** 고객이 받는 이자. 세금을 뗀 뒤의 금액이다. */
  public BigDecimal net() {
    return gross.subtract(totalTax());
  }
}
