package com.jbank.product.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.common.BankDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.TimeZone;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class DepositInterestTest {

  // 100000 × 0.0333 × 7 / 12 = 1942.5
  @ParameterizedTest
  @CsvSource({"1000000, 0.0320, 12, 32000", "1000000, 0.0300, 6, 15000", "100000, 0.0333, 7, 1942"})
  void 만기_이자는_연이율과_개월_수로_계산하고_원_미만을_버린다(
      BigDecimal amount, BigDecimal rate, int months, BigDecimal expected) {
    DepositInterest interest = atMaturity(amount, rate, months);

    assertThat(interest.gross()).isEqualByComparingTo(expected);
  }

  // 세전 이자가 그대로 나오도록 1년, 금리 100%로 계산한다.
  @ParameterizedTest
  @CsvSource({
    "71, 0, 0, 71", // 9.94원과 0.99원
    "72, 10, 0, 62", // 10.08원
    "714, 90, 0, 624", // 9.996원
    "715, 100, 10, 605", // 10.01원
    "9863, 1380, 130, 8353",
    "0.99, 0, 0, 0",
  })
  void 소득세와_지방소득세는_따로_계산해_각각_10원_미만을_버린다(
      BigDecimal gross, BigDecimal incomeTax, BigDecimal localIncomeTax, BigDecimal net) {
    DepositInterest interest = atMaturity(gross, BigDecimal.ONE, 12);

    assertThat(interest.incomeTax()).isEqualByComparingTo(incomeTax);
    assertThat(interest.localIncomeTax()).isEqualByComparingTo(localIncomeTax);
    assertThat(interest.net()).isEqualByComparingTo(net);
  }

  private static DepositInterest atMaturity(BigDecimal amount, BigDecimal rate, int months) {
    Product product =
        new Product("TEST", "정기예금", rate, BigDecimal.ONE, months, ProductStatus.ON_SALE);
    LocalDate subscribed = LocalDate.parse("2026-01-02");
    ProductContract contract =
        new ProductContract(
            1L,
            product,
            1L,
            amount,
            BankDay.startOf(subscribed),
            BankDay.startOf(subscribed.plusMonths(months)),
            null);
    return DepositInterest.atMaturity(contract, ContractTerms.of(product));
  }

  /** 연 3%, 100만 원. 금리는 그날 적용한 연이율이다. */
  @ParameterizedTest
  @CsvSource({
    // 계약 365일: 50%는 182.5일, 75%는 273.75일
    "2026-01-02, 12, 2026-01-02, 0, 0.001, 0",
    "2026-01-02, 12, 2026-01-03, 1, 0.001, 2",
    "2026-01-02, 12, 2026-02-01, 30, 0.001, 82",
    "2026-01-02, 12, 2026-02-02, 31, 0.012, 1019",
    "2026-01-02, 12, 2026-07-03, 182, 0.012, 5983",
    "2026-01-02, 12, 2026-07-04, 183, 0.018, 9024",
    "2026-01-02, 12, 2026-07-21, 200, 0.018, 9863",
    "2026-01-02, 12, 2026-10-02, 273, 0.018, 13463",
    "2026-01-02, 12, 2026-10-03, 274, 0.024, 18016",
    "2026-01-02, 12, 2027-01-01, 364, 0.024, 23934",
    // 계약 366일(윤일을 지난다): 50%는 183일, 75%는 274.5일
    "2028-01-02, 12, 2028-07-02, 182, 0.012, 5983",
    "2028-01-02, 12, 2028-07-03, 183, 0.018, 9024",
    "2028-01-02, 12, 2028-10-02, 274, 0.018, 13512",
    "2028-01-02, 12, 2028-10-03, 275, 0.024, 18082",
    // 1월 31일의 한 달 뒤는 2월 말일이다
    "2026-01-31, 12, 2026-02-27, 27, 0.001, 73",
    "2026-01-31, 12, 2026-02-28, 28, 0.012, 920",
    // 한두 달짜리 계약은 한 달이 안 됐으면 비율이 높아도 첫 줄이다
    "2026-01-02, 1, 2026-01-22, 20, 0.001, 54",
    "2026-01-01, 2, 2026-01-31, 30, 0.001, 82",
    "2026-01-01, 2, 2026-02-01, 31, 0.018, 1528",
  })
  void 중도해지_금리는_맡긴_기간에_따라_달라진다(
      LocalDate subscribed,
      int months,
      LocalDate day,
      int heldDays,
      BigDecimal rate,
      BigDecimal gross) {
    DepositInterest interest = atTermination("1000000", "0.03", subscribed, months, day);

    assertThat(interest.heldDays()).isEqualTo(heldDays);
    assertThat(interest.appliedRate()).isEqualByComparingTo(rate);
    assertThat(interest.gross()).isEqualByComparingTo(gross);
  }

  @ParameterizedTest
  @CsvSource({"0, 0", "0.0005, 0.0005", "0.0010, 0.001", "0.0300, 0.001"})
  void 첫_달의_금리는_가입_금리를_넘지_않는다(String contractRate, BigDecimal expected) {
    LocalDate subscribed = LocalDate.parse("2026-01-02");

    assertThat(
            atTermination("1000000", contractRate, subscribed, 12, subscribed.plusDays(10))
                .appliedRate())
        .isEqualByComparingTo(expected);
  }

  // 23:59에 가입해 00:00에 해지하면 하루다. 서버 시간대로 날짜를 세면 0일이 된다.
  @ParameterizedTest
  @ValueSource(strings = {"UTC", "Asia/Seoul", "America/New_York"})
  void 맡긴_날수는_서버_시간대와_관계없이_한국_시각의_날짜로_센다(String zone) {
    TimeZone original = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone(zone));
    try {
      Product product = product("0.03", 12);
      OffsetDateTime subscribedAt = OffsetDateTime.parse("2026-03-01T23:59:00+09:00");
      ProductContract contract =
          new ProductContract(
              1L,
              product,
              1L,
              new BigDecimal("1000000"),
              subscribedAt.withOffsetSameInstant(ZoneOffset.UTC),
              BankDay.plusMonths(subscribedAt, 12),
              null);
      LocalDate day = BankDay.of(OffsetDateTime.parse("2026-03-02T00:00:00+09:00").toInstant());

      assertThat(DepositInterest.atTermination(contract, ContractTerms.of(product), day).heldDays())
          .isEqualTo(1);
    } finally {
      TimeZone.setDefault(original);
    }
  }

  private static DepositInterest atTermination(
      String amount, String rate, LocalDate subscribed, int months, LocalDate day) {
    Product product = product(rate, months);
    OffsetDateTime subscribedAt = BankDay.startOf(subscribed);
    return DepositInterest.atTermination(
        new ProductContract(
            1L,
            product,
            1L,
            new BigDecimal(amount),
            subscribedAt,
            BankDay.plusMonths(subscribedAt, months),
            null),
        ContractTerms.of(product),
        day);
  }

  private static Product product(String rate, int months) {
    return new Product(
        "TEST", "정기예금", new BigDecimal(rate), BigDecimal.ONE, months, ProductStatus.ON_SALE);
  }
}
