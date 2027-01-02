package com.jbank.auth.dto;

import com.jbank.auth.domain.OperatorRole;
import jakarta.validation.constraints.NotNull;

public record OperatorRoleChangeRequest(@NotNull OperatorRole role) {}
