package com.jbank.product.dto;

import com.jbank.account.domain.AccountStatus;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.PayoutIssue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record ContractSummaryResponse(
    String contractNumber,
    String productCode,
    @Schema(description = "판매가 끝난 상품의 이름도 나온다") String productName,
    BigDecimal subscriptionAmount,
    OffsetDateTime subscribedAt,
    OffsetDateTime maturityAt,
    ContractStatus status,
    @Schema(nullable = true, description = "가입할 때의 연이율. 알 수 없는 예전 계약이면 null")
        BigDecimal interestRate,
    @Schema(description = "가입금을 꺼낸 계좌번호. 만기와 중도해지의 돈도 이 계좌로 들어온다") String accountNumber,
    AccountStatus accountStatus,
    @Schema(
            nullable = true,
            description =
                "앞으로 받을 총액. 가입 중이면 만기까지 둘 때의 세후 금액, 받지 못한 돈이 있으면 그 금액이다. 이미 받았거나 지급을 보류한 계약이면 null")
        BigDecimal receivableAmount,
    @Schema(
            nullable = true,
            description = "ON_HOLD 가입금 확인이 필요해 지급을 보류함, UNPAID 만기가 지났지만 받지 못함. 해당하지 않으면 null")
        PayoutIssue payoutIssue,
    @Schema(nullable = true, description = "돈을 돌려준 내역. 아직 받지 않았거나 기록이 없는 예전 계약이면 null")
        ContractPayoutResponse payout) {}
