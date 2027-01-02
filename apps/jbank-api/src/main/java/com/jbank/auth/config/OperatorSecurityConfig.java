package com.jbank.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.auth.service.OperatorAuthService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * 운영자 경로 전용 필터체인(ADR 0016). 고객 필터체인(SecurityConfig)보다 먼저 경로를 확인한다.
 *
 * <p>인증(401) → 비밀번호 변경 필요(403 AUTH_007) → 역할(403 COMMON_003) → CSRF(403 COMMON_007) 순으로 판정한다. 고객에게는
 * 운영자용 CSRF 쿠키가 없어서, CSRF를 먼저 보면 권한이 없는 요청이 "위조 방지 토큰 오류"로 보인다.
 */
@Configuration
public class OperatorSecurityConfig {

  private static final String ADMIN = "/api/v1/admin";
  private static final String LOGIN_PATH = ADMIN + "/auth/login";
  private static final String DEMO_LOGIN_PATH = ADMIN + "/auth/demo-login";
  private static final String LOGOUT_PATH = ADMIN + "/auth/logout";

  /** 임시 비밀번호를 아직 바꾸지 않은 운영자에게 역할 대신 주는 권한. */
  static final String PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED";

  // 아래 허용표에서 쓰는 역할 묶음.
  private static final String[] READ = {"VIEWER", "PROCESSOR", "ADMIN", "DEMO"};
  private static final String[] PROCESS = {"PROCESSOR", "ADMIN"};

  static final RequestMatcher OPERATOR_PATHS =
      new OrRequestMatcher(
          PathPatternRequestMatcher.withDefaults().matcher("/api/v1/admin/**"),
          PathPatternRequestMatcher.withDefaults()
              .matcher(HttpMethod.PATCH, "/api/v1/accounts/{accountId}/status"));

  @Bean
  @Order(1)
  public SecurityFilterChain operatorSecurityFilterChain(
      HttpSecurity http,
      JwtTokenProvider jwtTokenProvider,
      OperatorAuthService operatorAuthService,
      ObjectMapper objectMapper)
      throws Exception {
    http.securityMatcher(OPERATOR_PATHS)
        .csrf(csrf -> csrf.disable()) // 이중제출 필터(CsrfDoubleSubmitFilter)로 대체한다.
        .cors(cors -> cors.configurationSource(SecurityConfig.corsConfigurationSource()))
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(HttpMethod.POST, LOGIN_PATH, DEMO_LOGIN_PATH)
                    .permitAll()
                    // 비밀번호를 바꿔야 하는 운영자도 쓸 수 있는 경로
                    .requestMatchers(HttpMethod.GET, ADMIN + "/me")
                    .hasRole("OPERATOR")
                    .requestMatchers(HttpMethod.POST, LOGOUT_PATH)
                    .hasRole("OPERATOR")
                    .requestMatchers(HttpMethod.POST, ADMIN + "/me/password")
                    .hasAnyAuthority(
                        PASSWORD_CHANGE_REQUIRED, "ROLE_VIEWER", "ROLE_PROCESSOR", "ROLE_ADMIN")
                    // 조회
                    .requestMatchers(
                        HttpMethod.GET,
                        ADMIN + "/customers/{customerId}",
                        ADMIN + "/accounts/{accountId}",
                        ADMIN + "/accounts/{accountId}/transactions",
                        ADMIN + "/release-requests",
                        ADMIN + "/summary",
                        ADMIN + "/audit-logs",
                        ADMIN + "/batch/jobs",
                        ADMIN + "/ctr-reports",
                        ADMIN + "/batch/executions",
                        ADMIN + "/daily-closings",
                        ADMIN + "/daily-closings/{closingId}",
                        ADMIN + "/daily-closings/{closingId}/accounts/{account}/entries",
                        ADMIN + "/reconciliations",
                        ADMIN + "/reconciliations/{reconciliationId}",
                        ADMIN + "/suspicious-transactions")
                    .hasAnyRole(READ)
                    .requestMatchers(HttpMethod.POST, ADMIN + "/customers/search")
                    .hasAnyRole(READ)
                    // 로그에는 가리지 못한 값이 남아 있을 수 있어 체험 계정에는 열지 않는다.
                    .requestMatchers(HttpMethod.POST, ADMIN + "/server-logs/search")
                    .hasAnyRole("VIEWER", "PROCESSOR", "ADMIN")
                    // 처리
                    .requestMatchers(HttpMethod.PATCH, "/api/v1/accounts/{accountId}/status")
                    .hasAnyRole(PROCESS)
                    .requestMatchers(
                        HttpMethod.POST,
                        ADMIN + "/accounts/{accountId}/release-requests",
                        ADMIN + "/release-requests/{releaseRequestId}/approve",
                        ADMIN + "/release-requests/{releaseRequestId}/reject",
                        ADMIN + "/release-requests/{releaseRequestId}/cancel",
                        ADMIN + "/suspicious-transactions/{suspiciousTransactionId}/assign",
                        ADMIN + "/suspicious-transactions/{suspiciousTransactionId}/conclude")
                    .hasAnyRole(PROCESS)
                    // 운영자 관리
                    .requestMatchers(HttpMethod.GET, ADMIN + "/operators")
                    .hasRole("ADMIN")
                    .requestMatchers(
                        HttpMethod.POST,
                        ADMIN + "/operators",
                        ADMIN + "/operators/{operatorId}/password-reset")
                    .hasRole("ADMIN")
                    .requestMatchers(
                        HttpMethod.PATCH,
                        ADMIN + "/operators/{operatorId}/role",
                        ADMIN + "/operators/{operatorId}/status")
                    .hasRole("ADMIN")
                    // 여기에 적지 않은 경로는 관리자에게도 열지 않는다. 새 API의 권한을 정하지 않은 채 배포되는
                    // 일을 막는다.
                    .anyRequest()
                    .denyAll())
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(new RestAuthenticationEntryPoint(objectMapper))
                    .accessDeniedHandler(new RestAccessDeniedHandler(objectMapper)))
        // 고객 쿠키만 있는 요청을 401이 아니라 403으로 구분하려고 고객 인증도 읽는다.
        .addFilterBefore(
            new JwtAuthenticationFilter(jwtTokenProvider),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(
            new OperatorAuthenticationFilter(operatorAuthService), JwtAuthenticationFilter.class)
        .addFilterAfter(
            CsrfDoubleSubmitFilter.forOperator(objectMapper, LOGIN_PATH, DEMO_LOGIN_PATH),
            AuthorizationFilter.class)
        .addFilterAfter(
            new DemoRequestLimitFilter(operatorAuthService, objectMapper, LOGOUT_PATH),
            CsrfDoubleSubmitFilter.class);
    return http.build();
  }
}
