package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.KycGrade;
import com.jbank.global.filter.RequestTraceIdFilter;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 모든 응답에 요청 번호가 있고, 요청마다 기록이 한 줄 남으며, 그 줄에 입력값이 없는지 확인한다. */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
@ExtendWith({OutputCaptureExtension.class, ProductionWebLogLevel.class})
class RequestLogIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String UNKNOWN = "알 수 없음";

  @BeforeEach
  void clearDemoLimits() {
    resetDemoLimits();
  }

  @Test
  void 성공과_거절_모두_요청_번호와_기록_한_줄이_남는다(CapturedOutput output) throws Exception {
    Session admin = operator(OperatorRole.ADMIN);
    Session viewer = operator(OperatorRole.VIEWER);
    Session customer = loginCustomer(saveCustomer(KycGrade.GENERAL));
    String account = "/api/v1/accounts/" + saveAccount(customer.id(), "0").getAccountId();

    assertLogged(output, get("/api/v1/products?MARKQUERY=1"), "GET /api/v1/products 200");
    assertLogged(
        output,
        withSession(get("/api/v1/accounts/MARKPATH"), customer),
        "GET /api/v1/accounts/{accountId} 400");
    assertLogged(output, get(account), "GET " + UNKNOWN + " 401");
    assertLogged(
        output, withSession(get("/api/v1/admin/operators"), viewer), "GET " + UNKNOWN + " 403");
    assertLogged(
        output,
        withSession(get("/api/v1/customers/" + customer.id() + "/MARKNONE"), customer),
        "GET " + UNKNOWN + " 404");
    assertLogged(output, put("/api/v1/auth/login"), "PUT " + UNKNOWN + " 405");
    // 이미 활성인 계좌를 다시 활성으로 바꿀 수 없다.
    assertLogged(
        output,
        withSession(patch(account + "/status"), admin)
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("targetStatus", "ACTIVE", "reason", "MARKBODY"))),
        "PATCH /api/v1/accounts/{accountId}/status 409");

    assertThat(logs(output)).doesNotContain("MARK");
    // 고객이 낸 400·404·409는 서버의 오류가 아니다. 오류로 남으면 진짜 장애를 찾기 어렵다.
    assertThat(logs(output).lines().map(this::read))
        .noneMatch(line -> line.at("/log/level").asText().equals("ERROR"));
  }

  @Test
  void 횟수_제한으로_거절한_요청에도_번호와_기록이_있다(CapturedOutput output) throws Exception {
    Session demo = demo();
    MockHttpServletResponse response;
    int calls = 0;
    do {
      response = call(demo, get("/api/v1/admin/summary"));
    } while (response.getStatus() == 200 && ++calls < 1000);

    assertThat(response.getStatus()).isEqualTo(429);
    assertThat(linesOf(output, response))
        .singleElement()
        .asString()
        .startsWith("GET " + UNKNOWN + " 429 ");
  }

  // 메서드와 주소는 보내는 쪽이 정한다. 기록의 모양을 바꾸거나 값을 남길 수 없어야 한다.
  @Test
  void 모르는_메서드와_없는_주소의_글자는_남지_않는다(CapturedOutput output) throws Exception {
    mockMvc.perform(request("MARKMETHOD", URI.create("/api/v1/products"))).andReturn();
    mockMvc.perform(get("/MARKADDRESS/%0aMARKLINE")).andReturn();

    assertThat(logs(output)).contains(RequestTraceIdFilter.REQUEST_LOGGER).doesNotContain("MARK");
  }

  @Test
  void 상태_확인_요청은_기록하지_않는다(CapturedOutput output) throws Exception {
    for (String path : List.of("/readyz", "/livez")) {
      mockMvc.perform(get(path)).andReturn();
    }

    assertThat(logs(output)).doesNotContain(RequestTraceIdFilter.REQUEST_LOGGER);
  }

  @Test
  void 본문은_기록하지_않는다(CapturedOutput output) throws Exception {
    assertLogged(
        output,
        post("/api/v1/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(Map.of("loginId", "MARKLOGIN", "password", "MARKPASSWORD"))),
        "POST /api/v1/auth/login 401");

    assertThat(logs(output)).doesNotContain("MARK");
  }

  private void assertLogged(
      CapturedOutput output, MockHttpServletRequestBuilder request, String expected)
      throws Exception {
    MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
    assertThat(linesOf(output, response))
        .as(expected)
        .singleElement()
        .asString()
        .matches(Pattern.quote(expected) + " \\d+ms");
  }

  /** 앱이 남긴 로그만. 시험 도구(MockMvc)도 같은 출력에 요청 본문을 그대로 찍는다. */
  private static String logs(CapturedOutput output) {
    return output
        .getAll()
        .lines()
        .filter(line -> line.startsWith("{"))
        .collect(Collectors.joining("\n"));
  }

  /** 그 응답의 요청 번호로 찾은 요청 기록. 운영자가 로그를 찾는 방법과 같다. */
  private List<String> linesOf(CapturedOutput output, MockHttpServletResponse response) {
    String requestId = response.getHeader(RequestTraceIdFilter.TRACE_ID_HEADER);
    assertThat(requestId).isNotBlank();
    return logs(output)
        .lines()
        .filter(line -> line.contains(requestId))
        .map(this::read)
        .filter(line -> line.at("/log/logger").asText().equals(RequestTraceIdFilter.REQUEST_LOGGER))
        .peek(line -> assertThat(line.at("/traceId").asText()).isEqualTo(requestId))
        .map(line -> line.at("/message").asText())
        .toList();
  }

  private JsonNode read(String line) {
    try {
      return objectMapper.readTree(line);
    } catch (Exception e) {
      throw new AssertionError("JSON이 아닌 로그: " + line, e);
    }
  }
}
