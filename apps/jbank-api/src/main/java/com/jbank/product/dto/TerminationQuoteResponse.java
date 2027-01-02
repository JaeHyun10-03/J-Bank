package com.jbank.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

@Schema(description = "지금 해지하면 받을 금액")
public record TerminationQuoteResponse(
    String contractNumber,
    @Schema(description = "맡긴 날수. 한국 시각의 날짜로 센다") int heldDays,
    @Schema(description = "중도해지 이자를 계산한 연이율") BigDecimal appliedRate,
    BigDecimal principal,
    @Schema(description = "세금을 떼기 전의 이자") BigDecimal grossInterest,
    BigDecimal incomeTax,
    BigDecimal localIncomeTax,
    @Schema(description = "원금과 세금을 뗀 이자의 합. 해지를 요청할 때 그대로 보낸다") BigDecimal totalAmount,
    @Schema(description = "받을 계좌번호") String accountNumber,
    @Schema(description = "만기까지 두면 받을 총액(세금을 뗀 금액)") BigDecimal maturityTotalAmount) {}
