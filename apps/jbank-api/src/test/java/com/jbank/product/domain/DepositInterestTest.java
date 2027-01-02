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
