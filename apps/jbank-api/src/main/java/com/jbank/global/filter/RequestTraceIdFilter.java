package com.jbank.global.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 모든 요청에 번호를 붙이고 처리 결과를 한 줄로 남긴다.
 *
 * <p>가장 먼저 실행한다. 보안 필터보다 뒤에 있으면 401·403·429로 거절된 요청에는 번호도 기록도 남지 않는다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestTraceIdFilter extends OncePerRequestFilter {

  public static final String TRACE_ID_HEADER = "X-Request-Id";
  public static final String TRACE_ID_MDC_KEY = "traceId";

  /** 요청 기록의 로거 이름. 서버 로그 검색이 이 이름으로 요청 기록을 골라낸다. */
  public static final String REQUEST_LOGGER = "jbank.request";

  private static final Logger requestLog = LoggerFactory.getLogger(REQUEST_LOGGER);

  private static final String UNKNOWN = "알 수 없음";

  // 배포 도구와 감시가 몇 초마다 부른다. 남기면 실제 요청이 묻힌다.
  private static final Set<String> HEALTH_PATHS = Set.of("/readyz", "/livez");

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String traceId = UUID.randomUUID().toString();
    long startedAt = System.nanoTime();
    boolean completed = false;
    try {
      MDC.put(TRACE_ID_MDC_KEY, traceId);
      response.setHeader(TRACE_ID_HEADER, traceId);
      filterChain.doFilter(request, response);
      completed = true;
    } finally {
      if (!HEALTH_PATHS.contains(request.getRequestURI())) {
        // 예외로 빠져나가면 상태 코드가 아직 정해지지 않았다. 서블릿 컨테이너가 500으로 답한다.
        int status =
            completed ? response.getStatus() : HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        requestLog.info(
            "{} {} {} {}ms",
            method(request),
            pathTemplate(request),
            status,
            TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
      }
      MDC.remove(TRACE_ID_MDC_KEY);
    }
  }

  // 메서드도 보내는 쪽이 정하는 글자다. 아는 것만 남긴다.
  private static String method(HttpServletRequest request) {
    return Arrays.stream(HttpMethod.values())
        .map(HttpMethod::name)
        .filter(name -> name.equals(request.getMethod()))
        .findFirst()
        .orElse(UNKNOWN);
  }

  // 주소에는 계좌·고객 번호가 들어 있다. 실제 주소 대신 "/accounts/{accountId}" 꼴만 남긴다.
  private static String pathTemplate(HttpServletRequest request) {
    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    // "/**"는 정적 파일 처리기다. 어떤 API에도 맞지 않은 주소가 여기로 온다.
    return pattern == null || "/**".equals(pattern.toString()) ? UNKNOWN : pattern.toString();
  }
}
