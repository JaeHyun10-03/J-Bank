package com.jbank.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record ContractTerminationRequest(
    @Schema(description = "화면에서 본 받을 총액. 지금 계산한 금액과 다르면 해지하지 않는다")
        @NotNull(message = "받을 총액은 필수입니다")
        BigDecimal expectedTotalAmount) {}
