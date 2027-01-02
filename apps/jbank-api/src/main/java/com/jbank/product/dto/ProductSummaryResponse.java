package com.jbank.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public record ProductSummaryResponse(
    String productCode,
    String productName,
    BigDecimal interestRate,
    BigDecimal minSubscriptionAmount,
    int contractPeriodMonths,
    @Schema(description = "이자에서 떼는 세금의 비율. 소득세와 지방소득세의 합") BigDecimal interestTaxRate,
    EarlyTerminationRatesResponse earlyTerminationRates) {}
