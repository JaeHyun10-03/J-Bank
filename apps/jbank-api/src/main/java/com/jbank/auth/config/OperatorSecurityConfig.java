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
 * <p>인증(401) → 역할(403 COMMON_003) → CSRF(403 COMMON_007) 순으로 판정한다. 고객에게는 운영자용 CSRF 쿠키가 없어서, CSRF를
 * 먼저 보면 권한이 없는 요청이 "위조 방지 토큰 오류"로 보인다.
 */
@Configuration
public class OperatorSecurityConfig {

  private static final String LOGIN_PATH = "/api/v1/admin/auth/login";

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
            auth -> auth.requestMatchers(LOGIN_PATH).permitAll().anyRequest().hasRole("OPERATOR"))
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
            CsrfDoubleSubmitFilter.forOperator(objectMapper, LOGIN_PATH),
            AuthorizationFilter.class);
    return http.build();
  }
}
