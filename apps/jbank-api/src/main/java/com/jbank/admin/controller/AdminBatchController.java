package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminBatchExecution;
import com.jbank.admin.dto.AdminBatchJob;
import com.jbank.admin.dto.AdminReconciliation;
import com.jbank.admin.dto.AdminReconciliationDetail;
import com.jbank.admin.dto.BatchJobName;
import com.jbank.admin.service.AdminBatchService;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "배치 현황", description = "운영자용 배치 실행과 원장 대사 결과 조회 API")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminBatchController {

  private final AdminBatchService adminBatchService;

  public AdminBatchController(AdminBatchService adminBatchService) {
    this.adminBatchService = adminBatchService;
  }

  @Operation(
      summary = "배치 잡 현황",
      description =
          """
          잡마다 마지막 실행과 마지막 성공을 줍니다. 실행한 적이 없는 잡도 나옵니다.
          NOT_CHECKED는 성공으로 끝났지만 할 일을 건너뛴 실행이고 마지막 성공에 넣지 않습니다.
          """)
  @GetMapping("/batch/jobs")
  public ResponseEntity<ApiResponse<List<AdminBatchJob>>> getBatchJobs() {
    return ResponseEntity.ok(ApiResponse.success(adminBatchService.getJobs()));
  }

  @Operation(
      summary = "배치 실행 이력",
      description = "최신순입니다. job을 생략하면 모든 잡입니다. 다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.")
  @GetMapping("/batch/executions")
  public ResponseEntity<ApiResponse<CursorPage<AdminBatchExecution>>> getBatchExecutions(
      @RequestParam(required = false) BatchJobName job,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size) {
    return ResponseEntity.ok(
        ApiResponse.success(adminBatchService.getExecutions(job, cursor, size)));
  }

  @Operation(
      summary = "원장 대사 결과",
      description = "최신순입니다. 차변·대변은 이체 거래만 더한 값입니다. 다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.")
  @GetMapping("/reconciliations")
  public ResponseEntity<ApiResponse<CursorPage<AdminReconciliation>>> getReconciliations(
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size) {
    return ResponseEntity.ok(
        ApiResponse.success(adminBatchService.getReconciliations(cursor, size)));
  }

  @Operation(summary = "원장 대사 상세", description = "어긋난 계좌를 계좌 번호 순으로 최대 100건 줍니다.")
  @GetMapping("/reconciliations/{reconciliationId}")
  public ResponseEntity<ApiResponse<AdminReconciliationDetail>> getReconciliation(
      @PathVariable Long reconciliationId) {
    return ResponseEntity.ok(
        ApiResponse.success(adminBatchService.getReconciliation(reconciliationId)));
  }
}
