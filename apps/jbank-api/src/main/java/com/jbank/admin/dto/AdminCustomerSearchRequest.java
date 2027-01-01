package com.jbank.admin.dto;

import com.jbank.global.paging.CursorPage;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/** 검색어가 주소와 접속 기록에 남지 않게 본문으로 받는다. */
public record AdminCustomerSearchRequest(
    @Schema(description = "검색어의 종류. 검색어가 있으면 필수") SearchType searchType,
    @Schema(description = "비우면 최근 가입순 전체") @Size(max = 100) String keyword,
    String cursor,
    @Schema(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) Integer size) {

  public enum SearchType {
    CUSTOMER_ID,
    LOGIN_ID,
    ACCOUNT_NUMBER,
    /** 앞부분 일치. 나머지는 정확히 일치해야 한다. */
    NAME
  }

  public boolean hasKeyword() {
    return keyword != null && !keyword.isBlank();
  }

  public int sizeOrDefault() {
    return size == null ? 20 : size;
  }

  // 검색어는 고객의 이름·아이디·계좌번호다. DEBUG 본문 로그에 남지 않게 가린다.
  @Override
  public String toString() {
    return "AdminCustomerSearchRequest[searchType=" + searchType + ", keyword=***]";
  }
}
