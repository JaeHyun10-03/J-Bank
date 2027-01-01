package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.testsupport.PhoneVerifications;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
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
 * 형식이 틀린 요청이 원인에 맞는 4xx로 답하고, 웹 로그를 TRACE로 켜도 본문의 입력값이 남지 않는지 확인한다. 로그가 JSON이라 표식 값에는 이스케이프되는
 * 문자(따옴표·역슬래시·슬래시)를 쓰지 않는다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false",
      PhoneVerifications.DEMO_EXPOSE,
      "logging.level.org.springframework.web=TRACE"
    })
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class MalformedRequestIntegrationTest {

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

  private static final String BAD_REQUEST = "COMMON_001_VALIDATION_FAILED";
  private static final String PASSWORD = "Passw0rd!2345";

  @LocalServerPort private int port;
  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;

  private record Session(String customerId, Cookie access, Cookie csrf) {}

  @Test
  void 읽을_수_없는_본문은_400이고_입력값이_응답과_로그에_없다(CapturedOutput output) throws Exception {
    String valid = objectMapper.writeValueAsString(customer("malformed01", "9003041111111"));
    Map<String, String> bodies = new LinkedHashMap<>();
    bodies.put("틀린 날짜", valid.replace("1990-03-04", "MARKDATE"));
    bodies.put("없는 열거값", valid.replace("FACE_TO_FACE", "MARKENUM"));
    bodies.put("따옴표 없는 실명번호", valid.replace("\"9003041111111\"", "MARKUNQUOTED"));
    bodies.put("문자열 자리의 객체", valid.replace("\"9003041111111\"", "{\"a\":\"MARKOBJECT\"}"));
    bodies.put("깨진 이스케이프", valid.replace("9003041111111", "MARKESCAPE\\q"));
    bodies.put("객체가 아닌 본문", "\"MARKROOT\"");
    bodies.put("빈 본문", "");
    bodies.put("잘린 JSON", "{\"name\":\"MARKTRUNCATED");

    Session session = signUp("malformed02", "9003042222222");
    SoftAssertions softly = new SoftAssertions();
    for (Map.Entry<String, String> body : bodies.entrySet()) {
      assertRejected(
          softly,
          body.getKey(),
          perform(post("/api/v1/customers").content(body.getValue())),
          400,
          BAD_REQUEST);
    }
    assertRejected(
        softly,
        "숫자가 아닌 금액",
        perform(
            withSession(
                transfer(
                    "{\"fromAccountNumber\":\"1\",\"toAccountNumber\":\"2\",\"amount\":\"MARKAMOUNT\"}"),
                session)),
        400,
        BAD_REQUEST);

    String log = output.getAll();
    // 예외 로그가 실제로 찍혔고 조사에 필요한 필드·위치가 남았는지 먼저 확인한다.
    for (String logged :
        List.of(
            "Could not resolve parameter",
            "Arguments: [org.springframework.http.converter.HttpMessageNotReadableException",
            "Resolved [org.springframework.http.converter.HttpMessageNotReadableException",
            "필드=birthDate, 줄=1, 칸=",
            "필드=identityVerificationMethod, 줄=1, 칸=",
            "필드=amount, 줄=1, 칸=",
            "JsonParseException, 줄=1, 칸=")) {
      softly.assertThat(log.contains(logged)).as("로그에 있어야 함: " + logged).isTrue();
    }
    for (String mark :
        List.of(
            "MARKDATE",
            "MARKENUM",
            "MARKUNQUOTED",
            "MARKOBJECT",
            "MARKESCAPE",
            "MARKROOT",
            "MARKTRUNCATED",
            "MARKAMOUNT")) {
      softly.assertThat(log.contains(mark)).as("로그에 없어야 함: " + mark).isFalse();
    }
    softly.assertAll();
  }

  @Test
  void 검증에_실패한_값은_로그에서_가려지고_안내_문구는_그대로다(CapturedOutput output) throws Exception {
    Session session = signUp("malformed03", "9003043333333");

    MockHttpServletResponse otp =
        perform(
            withSession(
                post("/api/v1/transfers/1/otp-verifications").content("{\"otpCode\":\"MARKOTP\"}"),
                session));
    MockHttpServletResponse memo =
        perform(
            withSession(
                transfer(
                    "{\"fromAccountNumber\":\"1\",\"toAccountNumber\":\"2\",\"amount\":\"1\",\"memo\":\""
                        + "MARKMEMO".repeat(26)
                        + "\"}"),
                session));

    SoftAssertions softly = new SoftAssertions();
    assertRejected(softly, "틀린 OTP", otp, 400, BAD_REQUEST);
    softly.assertThat(json(otp).at("/error/message").asText()).isEqualTo("OTP는 6자리 숫자여야 합니다");
    assertRejected(softly, "긴 메모", memo, 400, BAD_REQUEST);
    // 검증 실패 예외의 로그가 필드 이름과 함께 찍혔고 값만 가려졌는지 본다.
    List<String> resolved =
        output
            .getAll()
            .lines()
            .filter(line -> line.contains("Resolved [") && line.contains("rejected value ["))
            .toList();
    softly
        .assertThat(resolved)
        .singleElement()
        .asString()
        .contains("rejected value [***]", "on field 'otpCode'");
    // 이체는 멱등키 헤더에도 제약이 있어 본문 검증 실패가 다른 예외로 온다. 그 예외의 로그에는 값이 없다.
    softly
        .assertThat(output.getAll())
        .contains("Resolved [org.springframework.web.method.annotation.HandlerMethodValidation");
    for (String mark : List.of("MARKOTP", "MARKMEMO")) {
      softly.assertThat(output.getAll().contains(mark)).as("로그에 없어야 함: " + mark).isFalse();
    }
    softly.assertAll();
  }

  @Test
  void 타입이_틀린_경로_쿼리와_없는_정렬_필드는_400이다() throws Exception {
    Session session = signUp("malformed04", "9003044444444");
    MockHttpServletResponse opened =
        perform(
            withSession(
                post("/api/v1/accounts")
                    .content("{\"productType\":\"CHECKING\",\"initialDeposit\":\"0\"}"),
                session));
    String account = "/api/v1/accounts/" + json(opened).at("/data/accountId").asText();
    String customer = "/api/v1/customers/" + session.customerId();

    SoftAssertions softly = new SoftAssertions();
    for (String url :
        List.of(
            "/api/v1/accounts/MARKPATH",
            account + "/transactions?type=MARKQUERY",
            account + "/transactions?from=MARKDATE",
            "/api/v1/products?sort=MARKSORT",
            customer + "/accounts?sort=MARKSORT",
            customer + "/contracts?sort=MARKSORT",
            account + "/transactions?sort=MARKSORT")) {
      assertRejected(softly, url, perform(withSession(get(url), session)), 400, BAD_REQUEST);
    }
    softly.assertAll();
  }

  // MockMvc는 Tomcat의 multipart 해석을 거치지 않아 실제 포트로 보낸다.
  @Test
  void 지원하지_않는_메서드는_405_Content_Type은_415다(CapturedOutput output) throws Exception {
    // 한 항목의 실패가 나머지를 가리지 않게 모두 모아서 보고한다.
    SoftAssertions softly = new SoftAssertions();
    HttpResponse<String> method = http("PUT", "/api/v1/auth/login", "application/json", "{}");
    softly.assertThat(method.statusCode()).as("PUT 로그인").isEqualTo(405);
    softly.assertThat(code(method)).as("PUT 로그인").isEqualTo("COMMON_008_METHOD_NOT_ALLOWED");
    softly.assertThat(method.headers().firstValue("Allow")).as("PUT 로그인의 Allow").contains("POST");

    Map<String, String> bodies = new LinkedHashMap<>();
    bodies.put("text/plain", "MARKBODY");
    bodies.put("application/yaml", "birthDate: MARKBODY");
    bodies.put("multipart/form-data", "MARKBODY"); // boundary 없음
    bodies.put(
        "multipart/form-data; boundary=x",
        "--x\r\nContent-Disposition: form-data; name=\"a\"\r\n\r\nMARKBODY\r\n--x--\r\n");
    for (Map.Entry<String, String> entry : bodies.entrySet()) {
      HttpResponse<String> response =
          http("POST", "/api/v1/customers", entry.getKey(), entry.getValue());
      softly.assertThat(response.statusCode()).as(entry.getKey()).isEqualTo(415);
      softly
          .assertThat(code(response))
          .as(entry.getKey())
          .isEqualTo("COMMON_009_UNSUPPORTED_MEDIA_TYPE");
      softly
          .assertThat(response.headers().firstValue("Accept").orElse(""))
          .as(entry.getKey() + "의 Accept")
          .contains("application/json")
          .doesNotContain("yaml");
    }
    // 형식이 깨졌거나 없으면 Spring이 지원 형식을 알려주지 않을 수 있어 상태와 코드만 본다.
    for (String broken : new String[] {"notatype", null}) {
      HttpResponse<String> response = http("POST", "/api/v1/customers", broken, "{}");
      softly.assertThat(response.statusCode()).as("Content-Type " + broken).isEqualTo(415);
      softly.assertThat(code(response)).isEqualTo("COMMON_009_UNSUPPORTED_MEDIA_TYPE");
    }
    softly.assertThat(output.getAll().contains("MARKBODY")).as("로그에 없어야 함: 본문").isFalse();
    softly.assertAll();
  }

  private void assertRejected(
      SoftAssertions softly,
      String label,
      MockHttpServletResponse response,
      int status,
      String code)
      throws Exception {
    String body = new String(response.getContentAsByteArray(), "UTF-8");
    softly.assertThat(response.getStatus()).as(label).isEqualTo(status);
    softly.assertThat(json(response).at("/error/code").asText()).as(label).isEqualTo(code);
    softly.assertThat(body).as(label).doesNotContain("MARK", "com.jbank", "java.");
  }

  private Session signUp(String loginId, String residentRegNo) throws Exception {
    Map<String, String> body = customer(loginId, residentRegNo);
    // 가입에는 휴대폰 인증이 필요하다. 번호마다 발급 횟수가 제한돼 고객마다 다른 번호를 쓴다.
    body.put("phone", "010-7392-58" + loginId.substring(loginId.length() - 2));
    body.put(
        "phoneVerificationId",
        PhoneVerifications.verified(mockMvc, objectMapper, body.get("phone")).toString());
    MockHttpServletResponse registered =
        perform(post("/api/v1/customers").content(objectMapper.writeValueAsString(body)));
    assertThat(registered.getStatus()).isEqualTo(201);
    MockHttpServletResponse login =
        perform(
            post("/api/v1/auth/login")
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("loginId", loginId, "password", PASSWORD))));
    assertThat(login.getStatus()).isEqualTo(200);
    return new Session(
        json(login).at("/data/customerId").asText(),
        login.getCookie("access_token"),
        login.getCookie("XSRF-TOKEN"));
  }

  private static Map<String, String> customer(String loginId, String residentRegNo) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("name", "형식검증고객");
    body.put("loginId", loginId);
    body.put("password", PASSWORD);
    body.put("residentRegNo", residentRegNo);
    body.put("birthDate", "1990-03-04");
    body.put("phone", "010-1234-5678");
    body.put("address", "서울특별시 강남구");
    body.put("occupation", "회사원");
    body.put("identityVerificationMethod", "FACE_TO_FACE");
    body.put("transactionPurpose", "생활비 관리");
    body.put("fundSource", "근로소득");
    return body;
  }

  private static MockHttpServletRequestBuilder transfer(String body) {
    return post("/api/v1/transfers").header("Idempotency-Key", "malformed-key").content(body);
  }

  private static MockHttpServletRequestBuilder withSession(
      MockHttpServletRequestBuilder request, Session session) {
    return request
        .cookie(session.access(), session.csrf())
        .header("X-CSRF-TOKEN", session.csrf().getValue());
  }

  private MockHttpServletResponse perform(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(request.contentType(MediaType.APPLICATION_JSON))
        .andReturn()
        .getResponse();
  }

  private JsonNode json(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray());
  }

  // PUT은 이중제출 검증 대상이라도 로그인 경로는 예외라 컨트롤러 단계까지 간다.
  private HttpResponse<String> http(String method, String path, String contentType, String body)
      throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
            .method(method, HttpRequest.BodyPublishers.ofString(body));
    if (contentType != null) {
      request.header("Content-Type", contentType);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  private String code(HttpResponse<String> response) throws Exception {
    return objectMapper.readTree(response.body()).at("/error/code").asText();
  }
}
