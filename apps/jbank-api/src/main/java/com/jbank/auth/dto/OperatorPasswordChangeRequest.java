package com.jbank.auth.dto;

import jakarta.validation.constraints.NotBlank;

public record OperatorPasswordChangeRequest(
    @NotBlank String currentPassword, @NotBlank String newPassword) {

  @Override
  public String toString() {
    return "OperatorPasswordChangeRequest[currentPassword=***, newPassword=***]";
  }
}
