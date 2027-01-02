package com.jbank.admin.log;

import com.jbank.admin.dto.ServerLogSearchRequest.MinimumLevel;
import com.jbank.admin.dto.ServerLogSource;
import com.jbank.global.filter.RequestTraceIdFilter;
import org.springframework.boot.json.JsonWriter;

/** 검색 조건을 Loki의 검색식(LogQL)으로 바꾼다. 입력은 항상 따옴표로 감싼 글자가 되어 검색식의 일부가 될 수 없다. */
final class LokiQuery {

  private static final String BATCH_CONTAINER = "\".*-api-run-.*\"";
  private static final String REQUEST_LOGGER =
      quote("\"logger\":\"" + RequestTraceIdFilter.REQUEST_LOGGER + "\"");

  private static final JsonWriter<String> JSON = JsonWriter.standard();

  private LokiQuery() {}

  static String of(
      ServerLogSource source, MinimumLevel minimumLevel, String requestId, String keyword) {
    StringBuilder query = new StringBuilder(selector(source));
    if (minimumLevel != null) {
      // JSON 로그의 따옴표는 값 안에서는 \"로 적히므로 메시지에 든 같은 글자와 섞이지 않는다.
      // DB 로그는 줄의 머리에 있는 등급만 본다.
      String json = minimumLevel == MinimumLevel.ERROR ? "ERROR" : "ERROR|WARN";
      String database =
          minimumLevel == MinimumLevel.ERROR ? "ERROR|FATAL|PANIC" : "ERROR|FATAL|PANIC|WARNING";
      // 정규식은 느리다. 등급의 글자가 아예 없는 줄을 단순한 글자 찾기로 먼저 버린다.
      query.append(
          minimumLevel == MinimumLevel.ERROR
              ? " |~ `ERROR|FATAL|PANIC`"
              : " |~ `ERROR|FATAL|PANIC|WARN`");
      query.append(
          " |~ `\"level\":\"(%s)\"|^\\d{4}-\\d\\d-\\d\\d \\S+ \\S+ \\[\\d+\\] (%s): `"
              .formatted(json, database));
    }
    if (requestId != null) {
      query.append(" |= ").append(quote("\"traceId\":" + JSON.writeToString(requestId)));
    }
    if (keyword != null) {
      query.append(" |= ").append(quote(keyword));
      // 서버 로그는 JSON이라 따옴표·역슬래시·줄바꿈이 이스케이프된 모양으로 저장돼 있다.
      String json = JSON.writeToString(keyword);
      String escaped = json.substring(1, json.length() - 1);
      if (!escaped.equals(keyword)) {
        query.append(" or ").append(quote(escaped));
      }
    }
    return query.toString();
  }

  private static String selector(ServerLogSource source) {
    return switch (source) {
      case null -> "{service=~\"api|postgres\"}";
      case SERVER -> "{service=\"api\", container!~" + BATCH_CONTAINER + "} != " + REQUEST_LOGGER;
      case REQUEST -> "{service=\"api\", container!~" + BATCH_CONTAINER + "} |= " + REQUEST_LOGGER;
      case BATCH -> "{service=\"api\", container=~" + BATCH_CONTAINER + "}";
      case DATABASE -> "{service=\"postgres\"}";
    };
  }

  /** LogQL의 큰따옴표 문자열. Go의 문자열 규칙을 따른다. */
  static String quote(String value) {
    StringBuilder quoted = new StringBuilder("\"");
    for (char c : value.toCharArray()) {
      if (c == '"' || c == '\\') {
        quoted.append('\\').append(c);
      } else if (Character.isISOControl(c)) {
        quoted.append("\\u%04x".formatted((int) c));
      } else {
        quoted.append(c);
      }
    }
    return quoted.append('"').toString();
  }
}
