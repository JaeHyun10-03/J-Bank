package com.jbank.auth.controller;

import com.jbank.auth.config.CurrentOperatorId;
import com.jbank.auth.dto.OperatorProfileResponse;
import com.jbank.auth.service.OperatorAuthService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 인증", description = "운영자 로그인·로그아웃 API")
@RestController
@RequestMapping("/api/v1/admin/me")
public class OperatorProfileController {

  private final OperatorAuthService operatorAuthService;

  public OperatorProfileController(OperatorAuthService operatorAuthService) {
    this.operatorAuthService = operatorAuthService;
  }

  @Operation(summary = "내 운영자 정보", description = "지금의 역할과 비밀번호를 바꿔야 하는지를 줍니다.")
  @GetMapping
  public ResponseEntity<ApiResponse<OperatorProfileResponse>> getProfile(
      @CurrentOperatorId Long operatorId) {
    return ResponseEntity.ok(ApiResponse.success(operatorAuthService.getProfile(operatorId)));
  }
}
