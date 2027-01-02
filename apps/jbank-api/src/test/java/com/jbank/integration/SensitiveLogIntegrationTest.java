package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.testsupport.PhoneVerifications;
import jakarta.servlet.http.Cookie;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 웹 로그를 TRACE로 켜고 가입·로그인·재발급을 실제로 실행해 민감한 값이 로그에 남지 않는지 확인한다. 로그가 JSON이라 더미 값에는 이스케이프되는
 * 문자(따옴표·역슬래시· 슬래시)를 쓰지 않는다. 그런 문자가 있으면 누출돼도 문자열 검색에 걸리지 않는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false",
      PhoneVerifications.DEMO_EXPOSE,
      "logging.level.org.springframework.web=TRACE"
    })
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SensitiveLogIntegrationTest {

  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  static {
    POSTGRES.start();
    REDIS.start();
  }

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.jwt.secret", () -> "test-secret-key-at-least-32-bytes-long-for-hs256");
  }

  private static final String PASSWORD = "Passw0rd!2345";
  private static final String WRONG_PASSWORD = "Wr0ngPass!6789";

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;

  @Test
  void 가입_로그인_재발급의_민감한_값이_웹_TRACE_로그에_남지_않는다(CapturedOutput output) throws Exception {
    Map<String, String> customer = customer("masklog01", "9003041234567");
    assertThat(send(register(customer)).getStatus()).isEqualTo(201);

    // 검증 실패도 본문을 먼저 로그로 남긴다. 연락처만 비우고 나머지는 구분되는 값을 쓴다.
    Map<String, String> invalid = customer("masklog02", "9105062345678");
    invalid.put("phone", "");
    assertThat(send(register(invalid)).getStatus()).isEqualTo(400);

    assertThat(send(login("masklog01", WRONG_PASSWORD)).getStatus()).isEqualTo(401);
    MockHttpServletResponse login = send(login("masklog01", PASSWORD));
    assertThat(login.getStatus()).isEqualTo(200);
    MockHttpServletResponse refresh =
        send(refresh(login.getCookie("refresh_token"), login.getCookie("XSRF-TOKEN")));
    assertThat(refresh.getStatus()).isEqualTo(200);

    Map<String, String> secrets = new LinkedHashMap<>();
    for (String field :
        new String[] {
          "name",
          "password",
          "residentRegNo",
          "birthDate",
          "phone",
          "address",
          "occupation",
          "transactionPurpose",
          "fundSource"
        }) {
      secrets.put("가입 " + field, customer.get(field));
    }
    secrets.put("검증 실패한 가입 residentRegNo", invalid.get("residentRegNo"));
    secrets.put("틀린 비밀번호", WRONG_PASSWORD);
    putTokens(secrets, "로그인", login);
    putTokens(secrets, "재발급", refresh);

    String log = output.getAll();
    // 한 항목의 실패가 나머지를 가리지 않게 모두 모아서 보고한다.
    SoftAssertions softly = new SoftAssertions();
    // 본문·인자 로그가 실제로 찍혔는지 확인해야 아래 '없음'이 의미가 있다.
    for (String logged :
        new String[] {
          "to [CustomerRegisterRequest[",
          "to [LoginRequest[",
          "data=LoginResponse[",
          "data=RefreshResponse[",
          "Arguments: [CustomerRegisterRequest[",
          "Arguments: [RefreshToken[***]"
        }) {
      softly.assertThat(log.contains(logged)).as("로그에 있어야 함: " + logged).isTrue();
    }
    secrets.forEach(
        (label, value) -> {
          softly.assertThat(value).as(label + " 값").isNotBlank();
          softly.assertThat(log.contains(value)).as("로그에 없어야 함: " + label).isFalse();
        });
    softly.assertAll();
  }

  @Test
  void 재발급은_쿠키_세_개를_새로_주고_토큰이_없거나_잘못되면_401이다() throws Exception {
    assertThat(send(register(customer("masklog03", "9207083456789"))).getStatus()).isEqualTo(201);
    MockHttpServletResponse login = send(login("masklog03", PASSWORD));
    assertCsrfTokenMatchesCookie(login);

    Cookie csrf = login.getCookie("XSRF-TOKEN");
    assertRefreshRejected(refresh(null, csrf));
    assertRefreshRejected(refresh(new Cookie("refresh_token", ""), csrf));
    assertRefreshRejected(refresh(new Cookie("refresh_token", "not-a-jwt"), csrf));

    // JWT 시각은 초 단위라 같은 초에 재발급하면 access 토큰이 같을 수 있어, 매번 새로 만드는 두 값만 비교한다.
    MockHttpServletResponse refresh = send(refresh(login.getCookie("refresh_token"), csrf));
    assertThat(refresh.getStatus()).isEqualTo(200);
    assertCsrfTokenMatchesCookie(refresh);
    assertThat(refresh.getCookie("access_token").getValue()).isNotBlank();
    assertThat(refresh.getCookie("refresh_token").getValue())
        .isNotBlank()
        .isNotEqualTo(login.getCookie("refresh_token").getValue());
    assertThat(refresh.getCookie("XSRF-TOKEN").getValue()).isNotEqualTo(csrf.getValue());
  }

  private void assertRefreshRejected(MockHttpServletRequestBuilder request) throws Exception {
    MockHttpServletResponse response = send(request);
    assertThat(response.getStatus()).isEqualTo(401);
    assertThat(json(response).at("/error/code").asText())
        .isEqualTo("AUTH_003_REFRESH_TOKEN_INVALID");
  }

  // toString만 가리고 실제 응답 JSON은 그대로인지 확인한다.
  private void assertCsrfTokenMatchesCookie(MockHttpServletResponse response) throws Exception {
    assertThat(json(response).at("/data/csrfToken").asText())
        .isNotBlank()
        .isEqualTo(response.getCookie("XSRF-TOKEN").getValue());
  }

  private static void putTokens(
      Map<String, String> secrets, String step, MockHttpServletResponse response) {
    for (String cookie : new String[] {"access_token", "refresh_token", "XSRF-TOKEN"}) {
      secrets.put(step + " " + cookie, response.getCookie(cookie).getValue());
    }
  }

  private static Map<String, String> customer(String loginId, String residentRegNo) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("name", "가림검증고객");
    body.put("loginId", loginId);
    body.put("password", PASSWORD);
    body.put("residentRegNo", residentRegNo);
    body.put("birthDate", "1990-03-04");
    body.put("phone", "010-7391-58" + loginId.substring(loginId.length() - 2));
    body.put("address", "가림시 검증구 비공개로 77");
    body.put("occupation", "가림직업");
    body.put("identityVerificationMethod", "FACE_TO_FACE");
    body.put("transactionPurpose", "가림거래목적");
    body.put("fundSource", "가림자금출처");
    return body;
  }

  private MockHttpServletRequestBuilder register(Map<String, String> body) throws Exception {
    if (!body.get("phone").isEmpty()) {
      body.put(
          "phoneVerificationId",
          PhoneVerifications.verified(mockMvc, objectMapper, body.get("phone")).toString());
    }
    return post("/api/v1/customers").content(objectMapper.writeValueAsString(body));
  }

  private MockHttpServletRequestBuilder login(String loginId, String password) throws Exception {
    return post("/api/v1/auth/login")
        .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", password)));
  }

  private static MockHttpServletRequestBuilder refresh(Cookie refreshToken, Cookie csrf) {
    MockHttpServletRequestBuilder request =
        post("/api/v1/auth/refresh").cookie(csrf).header("X-CSRF-TOKEN", csrf.getValue());
    return refreshToken == null ? request : request.cookie(refreshToken);
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request.contentType(MediaType.APPLICATION_JSON))
        .andReturn()
        .getResponse();
  }

  private JsonNode json(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray());
  }
}
