package com.jbank.auth.controller;

import com.jbank.auth.config.CurrentOperatorId;
import com.jbank.auth.dto.OperatorCreateRequest;
import com.jbank.auth.dto.OperatorPasswordResetRequest;
import com.jbank.auth.dto.OperatorResponse;
import com.jbank.auth.dto.OperatorRoleChangeRequest;
import com.jbank.auth.dto.OperatorStatusChangeRequest;
import com.jbank.auth.service.OperatorManagementService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 관리", description = "관리자만 쓰는 운영자 계정 API")
@RestController
@RequestMapping("/api/v1/admin/operators")
public class OperatorManagementController {

  private final OperatorManagementService operatorManagementService;

  public OperatorManagementController(OperatorManagementService operatorManagementService) {
    this.operatorManagementService = operatorManagementService;
  }

  @Operation(summary = "운영자 목록")
  @GetMapping
  public ResponseEntity<ApiResponse<List<OperatorResponse>>> getOperators() {
    return ResponseEntity.ok(ApiResponse.success(operatorManagementService.list()));
  }

  @Operation(
      summary = "운영자 추가",
      description =
          """
          임시 비밀번호는 12자 이상, UTF-8 72바이트 이하입니다. 추가된 운영자는 비밀번호를 바꾸기 전까지 다른
          기능을 쓸 수 없습니다(403 AUTH_007). 체험 역할은 만들 수 없습니다.
          """)
  @PostMapping
  public ResponseEntity<ApiResponse<OperatorResponse>> createOperator(
      @Valid @RequestBody OperatorCreateRequest request, @CurrentOperatorId Long actorId) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(operatorManagementService.create(request, actorId)));
  }

  @Operation(summary = "운영자 역할 변경", description = "다음 요청부터 적용됩니다. 자기 역할은 바꿀 수 없습니다(409).")
  @PatchMapping("/{operatorId}/role")
  public ResponseEntity<ApiResponse<OperatorResponse>> changeOperatorRole(
      @PathVariable Long operatorId,
      @Valid @RequestBody OperatorRoleChangeRequest request,
      @CurrentOperatorId Long actorId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            operatorManagementService.changeRole(operatorId, request.role(), actorId)));
  }

  @Operation(
      summary = "운영자 사용 중지·재개",
      description = "중지하면 로그인과 이미 발급한 토큰이 바로 거절됩니다. 재개해도 예전 토큰은 쓸 수 없습니다.")
  @PatchMapping("/{operatorId}/status")
  public ResponseEntity<ApiResponse<OperatorResponse>> changeOperatorStatus(
      @PathVariable Long operatorId,
      @Valid @RequestBody OperatorStatusChangeRequest request,
      @CurrentOperatorId Long actorId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            operatorManagementService.changeStatus(operatorId, request.status(), actorId)));
  }

  @Operation(
      summary = "운영자 비밀번호 초기화",
      description = "이미 발급한 토큰을 모두 폐기하고 로그인 잠금을 풉니다. 자기 비밀번호는 초기화할 수 없습니다(409).")
  @PostMapping("/{operatorId}/password-reset")
  public ResponseEntity<Void> resetOperatorPassword(
      @PathVariable Long operatorId,
      @Valid @RequestBody OperatorPasswordResetRequest request,
      @CurrentOperatorId Long actorId) {
    operatorManagementService.resetPassword(operatorId, request.temporaryPassword(), actorId);
    return ResponseEntity.noContent().build();
  }
}
