package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.global.filter.RequestTraceIdFilter;
import com.jbank.product.service.ProductService;
import java.io.IOException;
import java.util.List;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;

/** 500이 나면 원인을 찾을 수 있는 오류 로그가 정확히 한 건 남고, 거기에 입력값이 없는지 확인한다. */
@ExtendWith({OutputCaptureExtension.class, ProductionWebLogLevel.class})
class UnexpectedErrorLogIntegrationTest extends AbstractRoleIntegrationTest {

  @MockitoSpyBean private ProductService productService;

  @Test
  void 예외의_종류와_원인과_스택을_남기고_메시지는_남기지_않는다(CapturedOutput output) throws Exception {
    doThrow(new IllegalStateException("MARKOUTER", new IllegalArgumentException("MARKCAUSE")))
        .when(productService)
        .list(any());

    JsonNode error = callAndReadError(output);

    assertThat(error.at("/message").asText())
        .isEqualTo("예상하지 못한 오류: java.lang.IllegalStateException");
    assertThat(error.at("/error/type").asText()).isEqualTo("java.lang.IllegalArgumentException");
    assertThat(error.at("/error/stack_trace").asText())
        .startsWith("java.lang.IllegalStateException")
        .contains("\tat com.jbank.integration.UnexpectedErrorLogIntegrationTest")
        .contains("Caused by: java.lang.IllegalArgumentException")
        .hasSizeLessThan(16 * 1024);
  }

  @Test
  void DB_오류는_SQL_상태와_제약_이름을_남기고_입력값은_남기지_않는다(CapturedOutput output) throws Exception {
    Customer existing = saveCustomer(KycGrade.GENERAL);
    jdbcTemplate.update(
        "update customers set login_id = 'MARKLOGINID' where customer_id = ?",
        existing.getCustomerId());
    Customer other = saveCustomer(KycGrade.GENERAL);
    ReflectionTestUtils.setField(other, "loginId", "MARKLOGINID");
    // 실제 유니크 제약 위반으로 난 예외를 그대로 쓴다.
    Throwable violation = catchThrowable(() -> customerRepository.saveAndFlush(other));
    assertThat(violation).hasStackTraceContaining("(login_id)=(MARKLOGINID)");
    doThrow(violation).when(productService).list(any());

    JsonNode error = callAndReadError(output);

    assertThat(error.at("/error/type").asText()).isEqualTo("org.postgresql.util.PSQLException");
    assertThat(error.at("/error/stack_trace").asText())
        .contains("DataIntegrityViolationException")
        .contains("PSQLException [SQLState=23505, 제약=uk_customers_login_id]");
  }

  @Test
  void 고객이_연결을_끊은_것은_오류로_남기지_않는다(CapturedOutput output) throws Exception {
    doAnswer(
            invocation -> {
              throw new HttpMessageNotWritableException(
                  "쓰기 실패", new ClientAbortException(new IOException("Broken pipe")));
            })
        .when(productService)
        .list(any());

    mockMvc.perform(get("/api/v1/products")).andReturn();

    assertThat(errors(output)).isEmpty();
  }

  /** 상품 목록을 불러 500을 받고, 출력 전체에서 하나뿐인 오류 로그를 돌려준다. */
  private JsonNode callAndReadError(CapturedOutput output) throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(get("/api/v1/products")).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(500);
    assertThat(response.getContentAsString()).contains("COMMON_006").doesNotContain("MARK");

    List<JsonNode> errors = errors(output);
    assertThat(errors).hasSize(1);
    assertThat(errors.get(0).at("/traceId").asText())
        .isEqualTo(response.getHeader(RequestTraceIdFilter.TRACE_ID_HEADER));
    assertThat(logs(output)).noneMatch(line -> line.contains("MARK"));
    return errors.get(0);
  }

  // 특정 로거가 아니라 출력 전체에서 센다. 프레임워크가 같은 오류를 메시지째 또 남기는 것을 잡으려는 것이다.
  private List<JsonNode> errors(CapturedOutput output) {
    return logs(output).stream()
        .map(
            line -> {
              try {
                return objectMapper.readTree(line);
              } catch (Exception e) {
                throw new AssertionError("JSON이 아닌 로그: " + line, e);
              }
            })
        .filter(line -> line.at("/log/level").asText().equals("ERROR"))
        .toList();
  }

  private static List<String> logs(CapturedOutput output) {
    return output.getAll().lines().filter(line -> line.startsWith("{")).toList();
  }
}
