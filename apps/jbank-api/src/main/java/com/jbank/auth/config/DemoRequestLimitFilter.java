package com.jbank.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.auth.service.OperatorAuthService;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.response.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.redisson.client.RedisException;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** 누구나 들어올 수 있는 체험 계정의 요청을 1분 단위로 제한한다. 일반 운영자는 세지 않는다. 로그아웃은 한도를 넘어도 막지 않는다. */
public class DemoRequestLimitFilter extends OncePerRequestFilter {

  private final OperatorAuthService operatorAuthService;
  private final ObjectMapper objectMapper;
  private final String logoutPath;

  public DemoRequestLimitFilter(
      OperatorAuthService operatorAuthService, ObjectMapper objectMapper, String logoutPath) {
    this.operatorAuthService = operatorAuthService;
    this.objectMapper = objectMapper;
    this.logoutPath = logoutPath;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (isDemo() && !logoutPath.equals(request.getRequestURI())) {
      ErrorCode error = check();
      if (error != null) {
        response.setStatus(error.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response
            .getWriter()
            .write(
                objectMapper.writeValueAsString(
                    ApiResponse.error(error.name(), error.getMessage())));
        return;
      }
    }
    filterChain.doFilter(request, response);
  }

  // 셀 수 없으면 제한 없이 열어 두지 않고 거절한다.
  private ErrorCode check() {
    try {
      return operatorAuthService.tryAcquireDemoRequest()
          ? null
          : ErrorCode.COMMON_010_TOO_MANY_REQUESTS;
    } catch (RedisException e) {
      logger.error("체험 요청 횟수를 셀 수 없습니다", e);
      return ErrorCode.COMMON_011_SERVICE_UNAVAILABLE;
    }
  }

  private static boolean isDemo() {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_DEMO".equals(authority.getAuthority()));
  }
}
