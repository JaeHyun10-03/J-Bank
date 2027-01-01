package com.jbank.admin.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;

/** 가린 로그 한 줄. */
public record ServerLogLine(
    OffsetDateTime at,
    ServerLogSource source,
    @Schema(description = "등급을 알 수 없는 줄은 null") ServerLogLevel level,
    String message,
    String logger,
    String requestId,
    @Schema(description = "예외의 종류") String errorType,
    String stackTrace,
    @Schema(description = "메시지나 스택이 길어 뒤를 잘랐는가") boolean truncated) {}
