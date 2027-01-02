package com.jbank.auth.controller;

import com.jbank.auth.config.CurrentOperatorId;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.auth.dto.OperatorPasswordChangeRequest;
import com.jbank.auth.dto.OperatorProfileResponse;
import com.jbank.auth.jwt.AuthCookieFactory;
import com.jbank.auth.service.OperatorAuthService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 인증", description = "운영자 로그인·로그아웃 API")
@RestController
@RequestMapping("/api/v1/admin/me")
public class OperatorProfileController {

  private final OperatorAuthService operatorAuthService;
  private final AuthCookieFactory cookieFactory;

  public OperatorProfileController(
      OperatorAuthService operatorAuthService, AuthCookieFactory cookieFactory) {
    this.operatorAuthService = operatorAuthService;
    this.cookieFactory = cookieFactory;
  }

  @Operation(summary = "내 운영자 정보", description = "지금의 역할과 비밀번호를 바꿔야 하는지를 줍니다.")
  @GetMapping
  public ResponseEntity<ApiResponse<OperatorProfileResponse>> getProfile(
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(ApiResponse.success(operatorAuthService.getProfile(viewer)));
  }

  @Operation(
      summary = "내 비밀번호 변경",
      description =
          """
          바꾸면 발급된 토큰을 모두 폐기하므로 새 비밀번호로 다시 로그인해야 합니다. 현재 비밀번호가 틀리면
          400(AUTH_008)이고 로그인 실패와 같은 횟수로 셉니다. 잠기면 423입니다.
          """)
  @PostMapping("/password")
  public ResponseEntity<Void> changePassword(
      @Valid @RequestBody OperatorPasswordChangeRequest request,
      @CurrentOperatorId Long operatorId,
      HttpServletResponse response) {
    operatorAuthService.changePassword(operatorId, request);
    response.addHeader(
        HttpHeaders.SET_COOKIE, cookieFactory.clearedOperatorTokenCookie().toString());
    response.addHeader(
        HttpHeaders.SET_COOKIE, cookieFactory.clearedOperatorCsrfTokenCookie().toString());
    return ResponseEntity.noContent().build();
  }
}
