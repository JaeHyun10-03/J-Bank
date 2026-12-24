package com.jbank.auth.config;

import com.jbank.auth.service.OperatorAuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.WebUtils;

/**
 * 운영자 경로에서 operator_token 쿠키를 읽어 운영자로 인증한다. 인증 주체는 운영자ID 문자열이다.
 *
 * <p>쿠키가 있는데 유효하지 않으면(만료·로그아웃·비활성) 함께 온 고객 인증도 지워 401이 되게 한다. 그대로 두면 세션이 끝난 운영자가 "권한 없음"을 보게 되어 다시
 * 로그인해야 한다는 것을 알 수 없다.
 */
public class OperatorAuthenticationFilter extends OncePerRequestFilter {

  private final OperatorAuthService operatorAuthService;

  public OperatorAuthenticationFilter(OperatorAuthService operatorAuthService) {
    this.operatorAuthService = operatorAuthService;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Cookie cookie = WebUtils.getCookie(request, "operator_token");
    if (cookie != null) {
      SecurityContextHolder.clearContext();
      operatorAuthService.authenticate(cookie.getValue()).ifPresent(this::setAuthentication);
    }
    filterChain.doFilter(request, response);
  }

  private void setAuthentication(Long operatorId) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                String.valueOf(operatorId),
                null,
                List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
  }
}
