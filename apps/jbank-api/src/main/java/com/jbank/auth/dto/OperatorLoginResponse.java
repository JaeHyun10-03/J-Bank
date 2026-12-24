package com.jbank.auth.dto;

import java.time.OffsetDateTime;

public record OperatorLoginResponse(
    String operatorId, String loginId, OffsetDateTime expiresAt, String csrfToken) {}
