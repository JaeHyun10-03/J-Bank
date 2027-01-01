package com.jbank.auth.dto;

import com.jbank.auth.domain.OperatorStatus;
import jakarta.validation.constraints.NotNull;

public record OperatorStatusChangeRequest(@NotNull OperatorStatus status) {}
