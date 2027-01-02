package com.jbank.product.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.common.BankDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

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
}
