package com.jbank.admin.dto;

import com.jbank.global.paging.CursorPage;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

/** 검색어에 고객의 값이 들어갈 수 있어 주소와 접속 기록에 남지 않게 본문으로 받는다. */
public record ServerLogSearchRequest(
    @Schema(description = "생략하면 전부") ServerLogSource source,
    @Schema(description = "생략하면 전부") MinimumLevel minimumLevel,
    @Schema(description = "이 요청이 남긴 로그만. DB 로그에는 요청 번호가 없다") @Size(min = 1, max = 100)
        String requestId,
    @Schema(description = "글자 그대로 찾는다") @Size(min = 1, max = 100) String keyword,
    @Schema(description = "생략하면 끝에서 1시간 전") OffsetDateTime from,
    @Schema(description = "이 시각은 포함하지 않는다. 생략하면 지금") OffsetDateTime to,
    String cursor,
    @Schema(defaultValue = "50") @Min(1) @Max(CursorPage.MAX_SIZE) Integer size) {

  /** 이 등급 이상만. */
  public enum MinimumLevel {
    ERROR,
    WARN
  }

  public int sizeOrDefault() {
    return size == null ? 50 : size;
  }

  // 검색어가 DEBUG 본문 로그에 남지 않게 가린다.
  @Override
  public String toString() {
    return "ServerLogSearchRequest[source=" + source + ", keyword=***]";
  }
}
