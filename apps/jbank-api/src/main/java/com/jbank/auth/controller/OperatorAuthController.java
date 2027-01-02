package com.jbank.auth.controller;

import com.jbank.auth.config.OperatorViewer;
import com.jbank.auth.dto.OperatorLoginRequest;
import com.jbank.auth.dto.OperatorLoginResponse;
import com.jbank.auth.jwt.AuthCookieFactory;
import com.jbank.auth.service.DemoOperatorService;
import com.jbank.auth.service.OperatorAuthResult;
import com.jbank.auth.service.OperatorAuthService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 인증", description = "운영자 로그인·로그아웃 API")
@RestController
@RequestMapping("/api/v1/admin/auth")
public class OperatorAuthController {

  private final OperatorAuthService operatorAuthService;
  private final DemoOperatorService demoOperatorService;
  private final AuthCookieFactory cookieFactory;

  public OperatorAuthController(
      OperatorAuthService operatorAuthService,
      DemoOperatorService demoOperatorService,
      AuthCookieFactory cookieFactory) {
    this.operatorAuthService = operatorAuthService;
    this.demoOperatorService = demoOperatorService;
    this.cookieFactory = cookieFactory;
  }

  @Operation(
      summary = "운영자 로그인",
      description =
          """
          operator_token과 OPERATOR-XSRF-TOKEN 쿠키를 30분 동안 발급합니다. 갱신 토큰은 없어 만료되면
          다시 로그인합니다. 5회 연속 실패하면 30분 동안 423(AUTH_002)이 납니다.
          """)
  @PostMapping("/login")
  public ResponseEntity<ApiResponse<OperatorLoginResponse>> login(
      @Valid @RequestBody OperatorLoginRequest request, HttpServletResponse response) {
    return signIn(operatorAuthService.login(request), response);
  }

  @Operation(
      summary = "체험 로그인",
      description =
          """
          비밀번호 없이 30분 동안 조회만 할 수 있습니다. 개인정보는 가린 값만 줍니다. 서버 설정
          jbank.operator.demo-login이 꺼져 있으면 404이고, 모두 합쳐 1분에 60회를 넘으면 429입니다.
          """)
  @PostMapping("/demo-login")
  public ResponseEntity<ApiResponse<OperatorLoginResponse>> demoLogin(
      HttpServletResponse response) {
    return signIn(demoOperatorService.login(), response);
  }

  private ResponseEntity<ApiResponse<OperatorLoginResponse>> signIn(
      OperatorAuthResult result, HttpServletResponse response) {
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        cookieFactory.operatorTokenCookie(result.operatorToken()).toString());
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        cookieFactory.operatorCsrfTokenCookie(result.body().csrfToken()).toString());
    return ResponseEntity.ok(ApiResponse.success(result.body()));
  }

  @Operation(
      summary = "운영자 로그아웃",
      description = "이 운영자에게 발급된 토큰을 모두 무효로 하고 운영자 쿠키 두 개를 만료시킵니다. 체험 계정은 쿠키만 지웁니다.")
  @PostMapping("/logout")
  public ResponseEntity<Void> logout(
      @Parameter(hidden = true) OperatorViewer viewer, HttpServletResponse response) {
    operatorAuthService.logout(viewer);
    response.addHeader(
        HttpHeaders.SET_COOKIE, cookieFactory.clearedOperatorTokenCookie().toString());
    response.addHeader(
        HttpHeaders.SET_COOKIE, cookieFactory.clearedOperatorCsrfTokenCookie().toString());
    return ResponseEntity.noContent().build();
  }
}
