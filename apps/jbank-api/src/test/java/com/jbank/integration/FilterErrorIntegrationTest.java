package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.global.filter.RequestTraceIdFilter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 인증 중에 DB 오류가 나면 401이 아니라 500이다. MockMvc에는 /error로 다시 보내는 단계가 없어 실제 포트로 확인한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
@ExtendWith(OutputCaptureExtension.class)
class FilterErrorIntegrationTest {

  private static final String LOGIN_ID = "filter-error-operator";
  private static final String PASSWORD = "Passw0rd!2345";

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
    registry.add("JBANK_OPERATOR_LOGIN_ID", () -> LOGIN_ID);
    registry.add("JBANK_OPERATOR_PASSWORD", () -> PASSWORD);
  }

  @LocalServerPort private int port;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void 운영자_인증_중_DB_오류는_500이고_오류_로그가_한_건_남는다(CapturedOutput output) throws Exception {
    String cookie = login();
    HttpResponse<String> response;
    jdbcTemplate.execute("alter table operators rename to operators_hidden");
    try {
      response = me(cookie);
    } finally {
      jdbcTemplate.execute("alter table operators_hidden rename to operators");
    }

    assertThat(response.statusCode()).isEqualTo(500);
    assertThat(objectMapper.readTree(response.body()).at("/error/code").asText())
        .isEqualTo("COMMON_006_INTERNAL_ERROR");
    String requestId =
        response.headers().firstValue(RequestTraceIdFilter.TRACE_ID_HEADER).orElseThrow();

    List<JsonNode> logs = logs(output);
    assertThat(logs)
        .filteredOn(line -> line.at("/log/level").asText().equals("ERROR"))
        .singleElement()
        .satisfies(
            line -> {
              assertThat(line.at("/traceId").asText()).isEqualTo(requestId);
              assertThat(line.at("/error/stack_trace").asText())
                  .contains("SQLState=42P01")
                  .doesNotContain("does not exist");
            });
    assertThat(logs)
        .filteredOn(line -> line.at("/traceId").asText().equals(requestId))
        .extracting(line -> line.at("/message").asText())
        .anyMatch(message -> message.startsWith("GET 알 수 없음 500 "));
  }

  @Test
  void 쿠키가_없거나_틀리면_지금처럼_401이다() throws Exception {
    assertThat(me("operator_token=broken").statusCode()).isEqualTo(401);
    assertThat(me("other=1").statusCode()).isEqualTo(401);
  }

  private String login() throws Exception {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(uri("/api/v1/admin/auth/login"))
                .header("Content-Type", "application/json")
                .POST(
                    HttpRequest.BodyPublishers.ofString(
                        objectMapper.writeValueAsString(
                            Map.of("loginId", LOGIN_ID, "password", PASSWORD)))));
    assertThat(response.statusCode()).isEqualTo(200);
    return response.headers().allValues("Set-Cookie").stream()
        .filter(value -> value.startsWith("operator_token="))
        .map(value -> value.substring(0, value.indexOf(';')))
        .findFirst()
        .orElseThrow();
  }

  private HttpResponse<String> me(String cookie) throws Exception {
    return send(HttpRequest.newBuilder(uri("/api/v1/admin/me")).header("Cookie", cookie));
  }

  private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private List<JsonNode> logs(CapturedOutput output) {
    return output
        .getAll()
        .lines()
        .filter(line -> line.startsWith("{"))
        .map(
            line -> {
              try {
                return objectMapper.readTree(line);
              } catch (Exception e) {
                throw new AssertionError("JSON이 아닌 로그: " + line, e);
              }
            })
        .toList();
  }
}
