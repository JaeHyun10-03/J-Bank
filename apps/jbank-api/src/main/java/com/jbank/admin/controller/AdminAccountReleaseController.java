package com.jbank.admin.controller;

import com.jbank.account.domain.ReleaseRequestStatus;
import com.jbank.admin.dto.AdminReleaseRequest;
import com.jbank.admin.dto.ReasonRequest;
import com.jbank.admin.service.AdminAccountReleaseService;
import com.jbank.auth.config.CurrentOperatorId;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "계좌 해제 승인", description = "정지·휴면 계좌를 정상으로 되돌리는 요청과 승인 API")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAccountReleaseController {

  private final AdminAccountReleaseService adminAccountReleaseService;

  public AdminAccountReleaseController(AdminAccountReleaseService adminAccountReleaseService) {
    this.adminAccountReleaseService = adminAccountReleaseService;
  }

  @Operation(summary = "해제 요청 목록", description = "최신순입니다. status를 생략하면 전체입니다.")
  @GetMapping("/release-requests")
  public ResponseEntity<ApiResponse<CursorPage<AdminReleaseRequest>>> getReleaseRequests(
      @RequestParam(required = false) ReleaseRequestStatus status,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size,
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(adminAccountReleaseService.list(status, cursor, size, viewer)));
  }

  @Operation(
      summary = "계좌 해제 요청",
      description = "정지·휴면 계좌만 요청할 수 있습니다(아니면 409 ACC_007). 계좌당 대기 중인 요청은 하나입니다(409).")
  @PostMapping("/accounts/{accountId}/release-requests")
  public ResponseEntity<ApiResponse<AdminReleaseRequest>> requestRelease(
      @PathVariable Long accountId,
      @Valid @RequestBody ReasonRequest request,
      @CurrentOperatorId Long operatorId) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(
            ApiResponse.success(
                adminAccountReleaseService.request(accountId, request.reason(), operatorId)));
  }

  @Operation(
      summary = "해제 승인",
      description =
          """
          계좌가 정상이 됩니다. 요청한 본인은 승인할 수 없습니다(403 ACC_016). 이미 처리된 요청이거나 요청자가 더는
          처리 권한이 없으면 409이고, 뒤의 경우 요청은 닫힙니다.
          """)
  @PostMapping("/release-requests/{releaseRequestId}/approve")
  public ResponseEntity<ApiResponse<AdminReleaseRequest>> approveRelease(
      @PathVariable Long releaseRequestId, @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(
        ApiResponse.success(adminAccountReleaseService.approve(releaseRequestId, operatorId)));
  }

  @Operation(summary = "해제 반려", description = "계좌 상태는 그대로입니다. 이미 처리된 요청이면 409입니다.")
  @PostMapping("/release-requests/{releaseRequestId}/reject")
  public ResponseEntity<ApiResponse<AdminReleaseRequest>> rejectRelease(
      @PathVariable Long releaseRequestId,
      @Valid @RequestBody ReasonRequest request,
      @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            adminAccountReleaseService.reject(releaseRequestId, request.reason(), operatorId)));
  }

  @Operation(summary = "해제 요청 취소", description = "요청한 본인만 할 수 있습니다(아니면 403).")
  @PostMapping("/release-requests/{releaseRequestId}/cancel")
  public ResponseEntity<ApiResponse<AdminReleaseRequest>> cancelRelease(
      @PathVariable Long releaseRequestId, @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(
        ApiResponse.success(adminAccountReleaseService.cancel(releaseRequestId, operatorId)));
  }
}
