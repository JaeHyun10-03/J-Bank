package com.jbank.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

public record UnpaidPayoutRequest(
    @Schema(description = "돈을 받을 본인 계좌의 번호") @NotBlank(message = "받을 계좌번호는 필수입니다")
        String accountNumber) {}
