package com.jbank.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.math.BigDecimal;

/** 가입할 때 고객이 본 조건. 계약에 저장해 두고 상품이 바뀌어도 그대로 쓴다. */
@Embeddable
public record ContractTerms(
    @Column(name = "interest_rate", precision = 5, scale = 4) BigDecimal interestRate,
    @Column(name = "contract_period_months") Integer contractPeriodMonths,
    @Enumerated(EnumType.STRING) @Column(name = "early_termination_rule", length = 10)
        EarlyTerminationRule earlyTerminationRule) {

  /** 상품의 지금 조건. */
  public static ContractTerms of(Product product) {
    return new ContractTerms(
        product.getInterestRate(), product.getContractPeriodMonths(), EarlyTerminationRule.V1);
  }
}
