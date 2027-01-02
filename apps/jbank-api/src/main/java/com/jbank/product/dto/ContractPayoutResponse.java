package com.jbank.product.dto;

import com.jbank.product.domain.ContractPayout;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.PayoutType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Schema(description = "계약의 돈을 돌려준 내역. 이자를 예전에 지급하고 원금만 준 지급이면 이자에 관한 값이 모두 null이다")
public record ContractPayoutResponse(
    String contractNumber,
    PayoutType payoutType,
    BigDecimal principal,
    @Schema(nullable = true) BigDecimal appliedRate,
    @Schema(nullable = true, description = "맡긴 날수") Integer heldDays,
    @Schema(nullable = true, description = "세금을 떼기 전의 이자") BigDecimal grossInterest,
    @Schema(nullable = true) BigDecimal incomeTax,
    @Schema(nullable = true) BigDecimal localIncomeTax,
    @Schema(description = "받은 총액. 원금과 세금을 뗀 이자의 합") BigDecimal totalAmount,
    @Schema(description = "받은 계좌번호") String accountNumber,
    OffsetDateTime paidAt) {

  public static ContractPayoutResponse of(ContractPayout payout, String accountNumber) {
    DepositInterest interest = payout.getInterest().orElse(null);
    return new ContractPayoutResponse(
        String.valueOf(payout.getContractId()),
        payout.getPayoutType(),
        payout.getPrincipal(),
        interest == null ? null : interest.appliedRate(),
        interest == null ? null : interest.heldDays(),
        interest == null ? null : interest.gross(),
        interest == null ? null : interest.incomeTax(),
        interest == null ? null : interest.localIncomeTax(),
        payout.getTotal(),
        accountNumber,
        payout.getPaidAt());
  }
}
