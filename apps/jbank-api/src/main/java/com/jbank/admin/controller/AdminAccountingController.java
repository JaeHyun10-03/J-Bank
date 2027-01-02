package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminAccountingEntry;
import com.jbank.admin.dto.AdminDailyClosing;
import com.jbank.admin.dto.AdminDailyClosingDetail;
import com.jbank.admin.service.AdminAccountingService;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import com.jbank.ledger.domain.GlAccount;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "일마감", description = "운영자용 일마감과 일계표 조회 API")
@RestController
@RequestMapping("/api/v1/admin/daily-closings")
public class AdminAccountingController {

  private final AdminAccountingService accountingService;

  public AdminAccountingController(AdminAccountingService accountingService) {
    this.accountingService = accountingService;
  }

  @Operation(
      summary = "일마감 목록",
      description =
          """
          최신순입니다. 회계를 시작한 시각의 기초잔액(OPENING)도 한 건으로 나오고, 같은 날의 마감과 번호가 다릅니다.
          다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.
          """)
  @GetMapping
  public ResponseEntity<ApiResponse<CursorPage<AdminDailyClosing>>> getDailyClosings(
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size) {
    return ResponseEntity.ok(ApiResponse.success(accountingService.getClosings(cursor, size)));
  }

  @Operation(summary = "일계표", description = "계정별 금액과 어긋난 거래, 늦게 들어온 기록입니다. 막힌 날의 금액은 확정된 값이 아닙니다.")
  @GetMapping("/{closingId}")
  public ResponseEntity<ApiResponse<AdminDailyClosingDetail>> getDailyClosing(
      @PathVariable long closingId) {
    return ResponseEntity.ok(ApiResponse.success(accountingService.getClosing(closingId)));
  }

  @Operation(
      summary = "일계표 한 계정의 내역",
      description =
          """
          그 마감에 들어간 기록의 최신순이고, 더하면 일계표의 차변·대변과 같습니다. 기초잔액과 막힌 날은 빈 목록입니다.
          다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.
          """)
  @GetMapping("/{closingId}/accounts/{account}/entries")
  public ResponseEntity<ApiResponse<CursorPage<AdminAccountingEntry>>> getAccountEntries(
      @PathVariable long closingId,
      @PathVariable GlAccount account,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size) {
    return ResponseEntity.ok(
        ApiResponse.success(accountingService.getEntries(closingId, account, cursor, size)));
  }
}
