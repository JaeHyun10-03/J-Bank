package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminSuspiciousTransaction;
import com.jbank.admin.dto.SuspiciousConclusionRequest;
import com.jbank.admin.service.AdminSuspiciousTransactionService;
import com.jbank.auth.config.CurrentOperatorId;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import com.jbank.support.fds.dto.SuspiciousTransactionSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "이상거래 탐지", description = "운영자용 이상거래 조회와 처리 API")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminSuspiciousTransactionController {

  private final AdminSuspiciousTransactionService suspiciousTransactionService;

  public AdminSuspiciousTransactionController(
      AdminSuspiciousTransactionService suspiciousTransactionService) {
    this.suspiciousTransactionService = suspiciousTransactionService;
  }

  @Operation(
      summary = "이상거래 탐지 결과 조회(API-022)",
      description =
          """
          FR-SUP-003 룰 기반 이상거래 탐지 결과를 최신순으로 조회합니다. ruleType, status, from, to는 선택이고
          기간을 생략하면 전체입니다. 다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다.
          운영자 로그인이 필요하며 고객이 호출하면 403이 납니다.
          """)
  @GetMapping("/suspicious-transactions")
  public ResponseEntity<ApiResponse<CursorPage<AdminSuspiciousTransaction>>>
      getSuspiciousTransactions(
          @RequestParam(required = false) FdsRuleType ruleType,
          @RequestParam(required = false) SuspiciousCaseStatus status,
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
              OffsetDateTime from,
          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
              OffsetDateTime to,
          @RequestParam(required = false) String cursor,
          @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size,
          @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(
            suspiciousTransactionService.search(
                new SuspiciousTransactionSearch(ruleType, status, from, to),
                cursor,
                size,
                viewer)));
  }

  @Operation(summary = "이상거래 맡기", description = "미확인 건의 담당자가 됩니다. 이미 누가 맡았거나 처리된 건이면 409입니다.")
  @PostMapping("/suspicious-transactions/{suspiciousTransactionId}/assign")
  public ResponseEntity<ApiResponse<AdminSuspiciousTransaction>> assignSuspiciousTransaction(
      @PathVariable Long suspiciousTransactionId, @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            suspiciousTransactionService.assign(suspiciousTransactionId, operatorId)));
  }

  @Operation(
      summary = "이상거래 결론",
      description =
          """
          확인 중인 건을 정상(CLEARED)이나 의심 확정(CONFIRMED)으로 끝냅니다. 담당자와 관리자만 할 수 있고(403)
          결론은 다시 바꿀 수 없습니다(409). 의심으로 확정해도 계좌가 자동으로 정지되지 않습니다.
          """)
  @PostMapping("/suspicious-transactions/{suspiciousTransactionId}/conclude")
  public ResponseEntity<ApiResponse<AdminSuspiciousTransaction>> concludeSuspiciousTransaction(
      @PathVariable Long suspiciousTransactionId,
      @Valid @RequestBody SuspiciousConclusionRequest request,
      @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            suspiciousTransactionService.conclude(
                suspiciousTransactionId, request.result(), request.memo(), operatorId)));
  }
}
