package com.jbank.admin.dto;

import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SuspiciousConclusionRequest(
    @Schema(description = "CLEARED(정상) 또는 CONFIRMED(의심 확정)") @NotNull SuspiciousCaseStatus result,
    @NotBlank @Size(max = 500) String memo) {}
