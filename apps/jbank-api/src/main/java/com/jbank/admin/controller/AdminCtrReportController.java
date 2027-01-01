package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminCtrReport;
import com.jbank.admin.service.AdminCtrReportService;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "고액현금거래", description = "운영자용 고액현금거래 보고대상 조회 API")
@RestController
@RequestMapping("/api/v1/admin/ctr-reports")
public class AdminCtrReportController {

  private final AdminCtrReportService ctrReportService;

  public AdminCtrReportController(AdminCtrReportService ctrReportService) {
    this.ctrReportService = ctrReportService;
  }

  @Operation(
      summary = "고액현금거래 보고대상 조회(API-021)",
      description =
          """
          거래일의 최신순입니다. from, to는 거래일이고 생략하면 전체입니다. 시작이 끝보다 늦으면 400입니다.
          실제 보고 기관에는 전송하지 않습니다. 다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.
          """)
  @GetMapping
  public ResponseEntity<ApiResponse<CursorPage<AdminCtrReport>>> getCtrReports(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size,
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(ctrReportService.search(from, to, cursor, size, viewer)));
  }
}
