package com.jbank.admin.log;

import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * 마지막으로 준 줄의 위치. 로그에는 번호가 없고 같은 시각의 줄이 여럿일 수 있어, 그 시각에 이미 준 줄의 지문을 함께 담는다.
 *
 * @param from 처음 검색한 기간의 시작. 기간을 생략하면 지금을 기준으로 정하므로, 이어 받는 동안 바뀌지 않게 담아 둔다.
 */
record LogCursor(long from, long at, Set<String> seen) {

  // 저장소가 한 번에 주는 줄 수(5,000)를 넘기지 않는 범위.
  private static final int MAX_SEEN = 4_000;

  String encode() {
    String value = from + "|" + at + "|" + String.join(",", seen);
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }

  /** 값이 없으면 null이다. */
  static LogCursor parse(String encoded) {
    if (encoded == null || encoded.isBlank()) {
      return null;
    }
    try {
      String[] parts =
          new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8)
              .split("\\|", 3);
      Set<String> seen = Set.copyOf(List.of(parts[2].split(",")));
      if (seen.size() > MAX_SEEN) {
        throw new IllegalArgumentException();
      }
      long from = Long.parseLong(parts[0]);
      long at = Long.parseLong(parts[1]);
      // 조작한 값으로 기간을 계산하면 뺄셈이 넘쳐 24시간 제한을 통과할 수 있다.
      if (from < 0 || at < from) {
        throw new IllegalArgumentException();
      }
      return new LogCursor(from, at, seen);
    } catch (RuntimeException e) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "다음 위치(cursor) 값이 올바르지 않습니다");
    }
  }
}
