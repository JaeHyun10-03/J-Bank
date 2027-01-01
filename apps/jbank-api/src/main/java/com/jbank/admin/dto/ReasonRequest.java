package com.jbank.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 해제 요청과 반려의 사유. */
public record ReasonRequest(@NotBlank @Size(max = 200) String reason) {}
