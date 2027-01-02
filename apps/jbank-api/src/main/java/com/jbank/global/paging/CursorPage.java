package com.jbank.global.paging;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.function.Function;

/** 커서로 이어 받는 목록의 한 쪽. 전체 건수는 세지 않는다. 쌓이기만 하는 표에서는 세는 비용이 계속 커지기 때문이다. */
public record CursorPage<T>(
    List<T> content, @Schema(description = "다음 쪽을 받을 때 넣는 값. 마지막 쪽이면 null") String nextCursor) {

  public static final int MAX_SIZE = 100;

  /**
   * @param rows 한 쪽보다 한 건 더 읽은 결과. 남은 것이 있는지를 이 한 건으로 안다.
   */
  public static <E, T> CursorPage<T> of(
      List<E> rows, int size, Function<E, Cursor> cursorOf, Function<E, T> mapper) {
    boolean hasNext = rows.size() > size;
    List<E> page = hasNext ? rows.subList(0, size) : rows;
    return new CursorPage<>(
        page.stream().map(mapper).toList(),
        hasNext ? cursorOf.apply(page.getLast()).encode() : null);
  }

  public <R> CursorPage<R> map(Function<T, R> mapper) {
    return new CursorPage<>(content.stream().map(mapper).toList(), nextCursor);
  }
}
