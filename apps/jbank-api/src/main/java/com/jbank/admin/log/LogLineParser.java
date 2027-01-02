package com.jbank.admin.log;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.admin.dto.ServerLogLevel;
import com.jbank.admin.dto.ServerLogLine;
import com.jbank.admin.dto.ServerLogSource;
import com.jbank.global.filter.RequestTraceIdFilter;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import org.springframework.stereotype.Component;

/** 저장된 한 줄을 가려서 운영자에게 보일 모양으로 바꾼다. 형식을 모르는 줄도 버리지 않는다. */
@Component
class LogLineParser {

  private static final int MAX_LENGTH = 20_000;

  private final ObjectMapper objectMapper;

  LogLineParser(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  ServerLogLine parse(RawLogLine raw) {
    OffsetDateTime at = Instant.ofEpochSecond(0, raw.at()).atOffset(ZoneOffset.UTC);
    if (raw.service().equals("postgres")) {
      return database(at, raw.line());
    }
    JsonNode json = readObject(raw.line());
    String message = text(json, "/message");
    if (message == null) {
      // 너무 길어 나뉘어 저장된 JSON의 조각일 수 있다. 줄바꿈과 따옴표를 되돌려야 가리는 규칙이 맞는다.
      message =
          raw.line().startsWith("{") || raw.line().contains("\\")
              ? unescape(raw.line())
              : raw.line();
    }
    String logger = text(json, "/log/logger");
    String maskedMessage = LogMask.text(message);
    String stackTrace = text(json, "/error/stack_trace");
    String maskedStack = stackTrace == null ? null : LogMask.text(stackTrace);
    return new ServerLogLine(
        at,
        source(raw, logger),
        level(text(json, "/log/level")),
        cut(maskedMessage),
        logger,
        text(json, "/traceId"),
        text(json, "/error/type"),
        cut(maskedStack),
        isLong(maskedMessage) || isLong(maskedStack));
  }

  private static ServerLogLine database(OffsetDateTime at, String line) {
    String masked = LogMask.databaseLine(line);
    Matcher head = LogMask.DATABASE_HEAD.matcher(line);
    ServerLogLevel level = null;
    if (head.find()) {
      level =
          switch (head.group(1)) {
            case "ERROR", "FATAL", "PANIC" -> ServerLogLevel.ERROR;
            case "WARNING" -> ServerLogLevel.WARN;
            case "LOG", "INFO", "NOTICE" -> ServerLogLevel.INFO;
              // DETAIL, STATEMENT처럼 앞 기록에 딸린 줄에는 등급이 없다.
            default -> null;
          };
      // 시각은 따로 준다. 그 길이는 가려도 바뀌지 않는다.
      masked = masked.substring(head.end());
    }
    return new ServerLogLine(
        at, ServerLogSource.DATABASE, level, cut(masked), null, null, null, null, isLong(masked));
  }

  private static ServerLogSource source(RawLogLine raw, String logger) {
    if (raw.container().contains("-api-run-")) {
      return ServerLogSource.BATCH;
    }
    return RequestTraceIdFilter.REQUEST_LOGGER.equals(logger)
        ? ServerLogSource.REQUEST
        : ServerLogSource.SERVER;
  }

  private JsonNode readObject(String line) {
    try {
      JsonNode json = objectMapper.readTree(line);
      return json.isObject() ? json : objectMapper.createObjectNode();
    } catch (JsonProcessingException e) {
      return objectMapper.createObjectNode();
    }
  }

  private static String text(JsonNode json, String path) {
    JsonNode value = json.at(path);
    return value.isTextual() ? value.asText() : null;
  }

  private static ServerLogLevel level(String value) {
    for (ServerLogLevel level : ServerLogLevel.values()) {
      if (level.name().equals(value)) {
        return level;
      }
    }
    return null;
  }

  private static String unescape(String line) {
    return line.replace("\\n", "\n").replace("\\t", "\t").replace("\\\"", "\"").replace("\\/", "/");
  }

  private static boolean isLong(String value) {
    return value != null && value.length() > MAX_LENGTH;
  }

  private static String cut(String value) {
    return isLong(value) ? value.substring(0, MAX_LENGTH) : value;
  }
}
