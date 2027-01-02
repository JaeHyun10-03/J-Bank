package com.jbank.product.dto;

import com.jbank.product.domain.ContractTerms;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Schema(description = "만기 전에 해지할 때의 연이율. 지금 가입하면 적용되는 표")
public record EarlyTerminationRatesResponse(
    @Schema(description = "가입하고 한 달이 되기 전의 연이율") BigDecimal firstMonthRate,
    @Schema(description = "한 달이 지난 뒤의 구간. 앞선 구간부터 차례로 있다") List<Tier> tiers) {

  @Schema(name = "EarlyTerminationRateTier")
  public record Tier(
      @Schema(description = "맡긴 날수가 계약 날수의 몇 퍼센트부터인가(포함)") int fromPercent, BigDecimal rate) {}

  public static EarlyTerminationRatesResponse of(ContractTerms terms) {
    var rule = terms.earlyTerminationRule();
    return new EarlyTerminationRatesResponse(
        scaled(rule.firstMonthRate().min(terms.interestRate())),
        rule.tiers().stream()
            .map(
                tier ->
                    new Tier(
                        tier.fromPercent(), scaled(tier.ratio().multiply(terms.interestRate()))))
            .toList());
  }

  private static BigDecimal scaled(BigDecimal rate) {
    return rate.setScale(6, RoundingMode.UNNECESSARY);
  }
}
