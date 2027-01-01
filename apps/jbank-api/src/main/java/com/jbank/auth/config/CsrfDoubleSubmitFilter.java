package com.jbank.auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.response.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 쿠키·헤더 이중제출 검증(API설계 2.8절). GET류와 로그인은 검증하지 않는다. 이 필터는 DispatcherServlet 이전 단계라
 * GlobalExceptionHandler를 못 타므로, 실패 응답을 직접 같은 ApiResponse 포맷으로 써준다.
 */
public class CsrfDoubleSubmitFilter extends OncePerRequestFilter {

  private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");
  // 로그인은 문서(API설계 2.8절)가 명시한 예외. 고객 등록은 로그인 이전 익명 사용자가
  // 호출하므로 XSRF-TOKEN 쿠키 자체가 존재할 수 없어 이중제출 검증이 성립하지 않는다.
  private static final Set<String> EXEMPT_PATHS =
      Set.of("/api/v1/auth/login", "/api/v1/customers", "/api/v1/customers/phone-verifications");
  // 인증번호 확인은 경로에 인증 ID가 있어 정확히 같은 모양만 예외로 둔다.
  private static final Pattern PHONE_CONFIRM_PATH =
      Pattern.compile("/api/v1/customers/phone-verifications/[0-9a-fA-F-]+/confirm");
  private static final String CUSTOMER_COOKIE_NAME = "XSRF-TOKEN";
  // 고객용과 이름을 나눠, 같은 브라우저에서 한쪽이 로그아웃·만료돼도 다른 쪽의 변경 요청이 막히지 않게 한다.
  private static final String OPERATOR_COOKIE_NAME = "OPERATOR-XSRF-TOKEN";
  private static final String HEADER_NAME = "X-CSRF-TOKEN";

  private final ObjectMapper objectMapper;
  private final String cookieName;
  private final Set<String> exemptPaths;

  public CsrfDoubleSubmitFilter(ObjectMapper objectMapper) {
    this(objectMapper, CUSTOMER_COOKIE_NAME, EXEMPT_PATHS);
  }

  private CsrfDoubleSubmitFilter(
      ObjectMapper objectMapper, String cookieName, Set<String> exemptPaths) {
    this.objectMapper = objectMapper;
    this.cookieName = cookieName;
    this.exemptPaths = exemptPaths;
  }

  /** 운영자 필터체인용. 로그인 전에는 CSRF 쿠키가 없으므로 로그인 경로만 예외로 둔다. */
  static CsrfDoubleSubmitFilter forOperator(ObjectMapper objectMapper, String... loginPaths) {
    return new CsrfDoubleSubmitFilter(objectMapper, OPERATOR_COOKIE_NAME, Set.of(loginPaths));
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (SAFE_METHODS.contains(request.getMethod())
        || exemptPaths.contains(request.getRequestURI())
        || PHONE_CONFIRM_PATH.matcher(request.getRequestURI()).matches()) {
      filterChain.doFilter(request, response);
      return;
    }

    Optional<String> cookieValue = readCookie(request);
    String headerValue = request.getHeader(HEADER_NAME);
    if (cookieValue.isEmpty() || !cookieValue.get().equals(headerValue)) {
      writeError(response);
      return;
    }
    filterChain.doFilter(request, response);
  }

  private Optional<String> readCookie(HttpServletRequest request) {
    if (request.getCookies() == null) {
      return Optional.empty();
    }
    return List.of(request.getCookies()).stream()
        .filter(cookie -> cookieName.equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst();
  }

  private void writeError(HttpServletResponse response) throws IOException {
    ErrorCode errorCode = ErrorCode.COMMON_007_CSRF_TOKEN_INVALID;
    response.setStatus(errorCode.getHttpStatus().value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding("UTF-8");
    response
        .getWriter()
        .write(
            objectMapper.writeValueAsString(
                ApiResponse.error(errorCode.name(), errorCode.getMessage())));
  }
}
