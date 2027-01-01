package com.jbank.global.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.exception.UnexpectedErrorLog;
import com.jbank.global.response.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 필터에서 난 예외를 컨트롤러의 예상하지 못한 오류와 같은 500으로 답한다.
 *
 * <p>잡지 않으면 서블릿 컨테이너가 {@code /error}로 다시 보내고, 그 주소가 인증을 요구해 401이 된다. 인증 중에 DB가 끊긴 장애가 로그인 만료로 보인다.
 * 보안 필터를 감싸야 하므로 그보다 먼저 실행한다. 지표 필터(HIGHEST_PRECEDENCE + 1)보다는 뒤에 둬 500이 지표에 잡힌다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class UnexpectedErrorFilter extends OncePerRequestFilter {

  private final ObjectMapper objectMapper;

  public UnexpectedErrorFilter(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      filterChain.doFilter(request, response);
    } catch (Exception e) {
      if (response.isCommitted()) {
        // 이미 일부를 보냈으면 500으로 바꿀 수 없다. 잘린 응답이 성공으로 보이지 않게 연결을 끊는다.
        throw e;
      }
      UnexpectedErrorLog.write(e);
      ErrorCode error = ErrorCode.COMMON_006_INTERNAL_ERROR;
      response.resetBuffer(); // 요청 번호 같은 헤더는 남긴다.
      response.setStatus(error.getHttpStatus().value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      response.setCharacterEncoding("UTF-8");
      response
          .getWriter()
          .write(
              objectMapper.writeValueAsString(ApiResponse.error(error.name(), error.getMessage())));
    }
  }
}
