package com.jbank.global.paging;

import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Base64;

/**
 * 마지막으로 받은 행의 위치. 다음 쪽은 이 행보다 뒤의 것부터 읽는다. 쪽 번호와 달리 받는 사이 새 행이 앞에 끼어도 같은 행이 다시 나오거나 빠지지 않는다.
 *
 * @param at 시각순 목록의 시각. 번호만으로 정렬하는 목록에서는 null이다.
 */
public record Cursor(OffsetDateTime at, long id) {

  public static Cursor of(long id) {
    return new Cursor(null, id);
  }

  public String encode() {
    String value = at == null ? String.valueOf(id) : at + "|" + id;
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(value.getBytes(StandardCharsets.UTF_8));
  }

  /** 번호만으로 정렬하는 목록의 커서. 값이 없으면 null이다. */
  public static Cursor parseId(String encoded) {
    return parse(encoded, false);
  }

  /** 시각과 번호로 정렬하는 목록의 커서. 값이 없으면 null이다. */
  public static Cursor parseTimed(String encoded) {
    return parse(encoded, true);
  }

  private static Cursor parse(String encoded, boolean timed) {
    if (encoded == null || encoded.isBlank()) {
      return null;
    }
    try {
      String value = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);
      if (!timed) {
        return of(Long.parseLong(value));
      }
      String[] parts = value.split("\\|", 2);
      return new Cursor(OffsetDateTime.parse(parts[0]), Long.parseLong(parts[1]));
    } catch (RuntimeException e) {
      // 해석 오류의 종류가 여러 가지지만 고객에게는 모두 "잘못된 커서"다.
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "다음 위치(cursor) 값이 올바르지 않습니다");
    }
  }
}
