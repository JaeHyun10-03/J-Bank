package com.jbank.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record OperatorPasswordResetRequest(@NotBlank String temporaryPassword) {

  @Override
  public String toString() {
    return "OperatorPasswordResetRequest[temporaryPassword=***]";
  }
}
