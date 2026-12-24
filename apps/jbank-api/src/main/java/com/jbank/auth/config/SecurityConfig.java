package com.jbank.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.auth.jwt.JwtTokenProvider;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * W3 정식 인증 필터체인. JWT 쿠키 인증 + CSRF 이중제출 검증 + 세션 미사용(STATELESS)으로 구성한다(API설계 2.2·2.8절). W1의 permitAll
 * 임시 설정을 여기서 교체한다.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

  private static final String[] PUBLIC_PATHS = {
    "/v3/api-docs/**",
    "/v3/api-docs.yaml",
    "/swagger-ui/**",
    "/swagger-ui.html",
    "/api/v1/customers",
    "/api/v1/customers/phone-verifications", // 가입 전이라 로그인할 수 없다
    "/api/v1/customers/phone-verifications/*/confirm",
    "/api/v1/auth/login",
    "/api/v1/auth/refresh",
    "/actuator/health/**", // kubelet이 인증 없이 readiness/liveness probe를 호출해야 함
    "/readyz", // 본 포트의 상태 확인 경로(관리 포트를 분리해도 본 포트에 남는다)
    "/livez",
    "/api/v1/products"
  };

  private final JwtTokenProvider jwtTokenProvider;
  private final ObjectMapper objectMapper;
  private final Environment environment;

  public SecurityConfig(
      JwtTokenProvider jwtTokenProvider, ObjectMapper objectMapper, Environment environment) {
    this.jwtTokenProvider = jwtTokenProvider;
    this.objectMapper = objectMapper;
    this.environment = environment;
  }

  @Bean
  public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
    http.csrf(csrf -> csrf.disable()) // 이중제출 필터(CsrfDoubleSubmitFilter)로 대체한다.
        .cors(cors -> cors.configurationSource(corsConfigurationSource()))
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.requestMatchers(PUBLIC_PATHS)
                    .permitAll()
                    .requestMatchers(new PrometheusScrapeRequestMatcher(environment))
                    .permitAll()
                    // 운영자 경로는 OperatorSecurityConfig가 먼저 받는다. 그 설정이 빠지거나 순서가
                    // 바뀌어도 고객에게 열리지 않도록 여기서도 막는다.
                    .requestMatchers(OperatorSecurityConfig.OPERATOR_PATHS)
                    .denyAll()
                    // 고객 API는 인증 주체를 고객ID로 해석한다. 다른 종류의 인증 주체가 생겨도
                    // 번호가 같은 고객으로 처리되지 않도록 역할까지 확인한다.
                    .requestMatchers("/api/v1/**")
                    .hasRole("CUSTOMER")
                    .anyRequest()
                    .authenticated())
        .exceptionHandling(
            ex ->
                ex.authenticationEntryPoint(new RestAuthenticationEntryPoint(objectMapper))
                    .accessDeniedHandler(new RestAccessDeniedHandler(objectMapper)))
        .addFilterBefore(
            new JwtAuthenticationFilter(jwtTokenProvider),
            UsernamePasswordAuthenticationFilter.class)
        .addFilterAfter(new CsrfDoubleSubmitFilter(objectMapper), JwtAuthenticationFilter.class);
    return http.build();
  }

  // localhost:3000은 로컬 프론트 개발용. 배포 프론트(j-bank.site, www.j-bank.site)는 서버 쪽 프록시로
  // 호출하지만, 프록시가 브라우저의 Origin 헤더를 그대로 넘기므로 여기서 CORS 검사를 받는다. 그래서 두
  // 프론트 출처도 허용한다. api.j-bank.site는 운영 Swagger용이다. Caddy가 TLS를 끝내 앱은 요청을 http로
  // 보므로, 같은 출처인 https Swagger의 POST도 교차 출처로 판정된다. 운영 도메인이 바뀌면 이 값도 바꿔야 한다.
  static CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration configuration = new CorsConfiguration();
    configuration.setAllowedOrigins(
        List.of(
            "http://localhost:3000",
            "https://api.j-bank.site",
            "https://www.j-bank.site",
            "https://j-bank.site"));
    configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "DELETE", "OPTIONS"));
    configuration.setAllowedHeaders(List.of("Content-Type", "X-CSRF-TOKEN", "Idempotency-Key"));
    configuration.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", configuration);
    return source;
  }
}
