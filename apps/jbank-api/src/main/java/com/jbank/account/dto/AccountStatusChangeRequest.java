package com.jbank.account.dto;

import com.jbank.account.domain.AccountStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AccountStatusChangeRequest(
    @NotNull AccountStatus targetStatus, @NotBlank @Size(max = 200) String reason) {}
