package com.jbank.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 비밀번호의 72바이트 상한은 글자 수가 아니라 UTF-8 길이라 서비스에서 확인한다.
public record OperatorLoginRequest(
    @NotBlank @Size(max = 50) String loginId, @NotBlank String password) {}
