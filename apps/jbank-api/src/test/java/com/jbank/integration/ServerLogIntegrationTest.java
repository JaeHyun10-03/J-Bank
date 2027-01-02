package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.auth.domain.OperatorRole;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.json.JsonWriter;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/** 저장소의 설정으로 띄운 실제 Loki에서 로그를 찾는다(REQ-03~06). */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
class ServerLogIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String PATH = "/api/v1/admin/server-logs/search";
  private static final String SERVER = "compose-api-1";
  private static final String BATCH = "compose-api-run-0a1b2c3d4e5f";
  private static final String POSTGRES_HEAD = "2027-01-01 10:40:37.786 UTC [9993] ";

  // 테스트 JVM이 끝날 때 Testcontainers가 정리한다.
  @SuppressWarnings("resource")
  private static final GenericContainer<?> LOKI =
      new GenericContainer<>("grafana/loki:3.7.8")
          .withCopyFileToContainer(
              MountableFile.forHostPath(
                  Path.of("../../infra/compose/observability/loki.yml").toAbsolutePath()),
              "/etc/loki/loki.yml")
          .withCommand("-config.file=/etc/loki/loki.yml")
          .withExposedPorts(3100)
          .waitingFor(Wait.forHttp("/ready").withStartupTimeout(Duration.ofMinutes(2)));

  private static final HttpClient HTTP = HttpClient.newHttpClient();

  /** 시험마다 다른 표시. 앞 시험이 넣은 줄과 섞이지 않게 검색어로 쓴다. */
  private final String mark = "m" + UUID.randomUUID().toString().replaceAll("[^a-f]", "") + "z";

  private final long now = TimeUnit.MILLISECONDS.toNanos(System.currentTimeMillis());
  private Session viewer;

  @DynamicPropertySource
  static void loki(DynamicPropertyRegistry registry) {
    LOKI.start();
    registry.add(
        "jbank.server-log.loki-url",
        () -> "http://" + LOKI.getHost() + ":" + LOKI.getMappedPort(3100));
  }

  @BeforeEach
  void login() throws Exception {
    viewer = operator(OperatorRole.VIEWER);
  }

  @Test
  void 종류와_등급과_요청_번호와_검색어로_거른다() throws Exception {
    push("api", SERVER, now - 6, json("ERROR", "com.jbank.A", "서버오류 " + mark, "req-1"));
    push("api", SERVER, now - 5, json("WARN", "com.jbank.A", "서버경고 " + mark, "req-2"));
    // 메시지에 등급이나 로거처럼 보이는 글자가 있어도 속지 않는다.
    push(
        "api",
        SERVER,
        now - 4,
        json(
            "INFO",
            "com.jbank.A",
            "서버정보 \"level\":\"ERROR\" \"logger\":\"jbank.request\" \"traceId\":\"req-1\" ERROR:  "
                + mark,
            "req-2"));
    push("api", SERVER, now - 3, json("INFO", "jbank.request", "요청 " + mark, "req-1"));
    push("api", BATCH, now - 2, json("ERROR", "com.jbank.B", "배치오류 " + mark, null));
    push("postgres", "compose-postgres-1", now - 1, POSTGRES_HEAD + "ERROR:  DB오류 " + mark);
    push("postgres", "compose-postgres-1", now, POSTGRES_HEAD + "WARNING:  DB경고 " + mark);
    for (String other : List.of("grafana", "postgres-exporter", "loki")) {
      push(other, "compose-" + other + "-1", now, json("ERROR", "x", "다른서비스 " + mark, "req-1"));
    }

    assertThat(found(Map.of()))
        .containsExactly("DB경고", "DB오류", "배치오류", "요청", "서버정보", "서버경고", "서버오류");
    assertThat(found(Map.of("source", "SERVER"))).containsExactly("서버정보", "서버경고", "서버오류");
    assertThat(found(Map.of("source", "REQUEST"))).containsExactly("요청");
    assertThat(found(Map.of("source", "BATCH"))).containsExactly("배치오류");
    assertThat(found(Map.of("source", "DATABASE"))).containsExactly("DB경고", "DB오류");
    assertThat(found(Map.of("minimumLevel", "ERROR"))).containsExactly("DB오류", "배치오류", "서버오류");
    assertThat(found(Map.of("minimumLevel", "WARN")))
        .containsExactly("DB경고", "DB오류", "배치오류", "서버경고", "서버오류");
    assertThat(found(Map.of("requestId", "req-1"))).containsExactly("요청", "서버오류");
    assertThat(found(Map.of("requestId", "req"))).isEmpty();
    assertThat(found(Map.of("requestId", "req-1", "source", "SERVER", "minimumLevel", "ERROR")))
        .containsExactly("서버오류");
  }

  @Test
  void 줄의_내용을_나눠서_준다() throws Exception {
    push(
        "api",
        SERVER,
        now,
        "{\"log\":{\"level\":\"ERROR\",\"logger\":\"com.jbank.A\"},\"message\":\"실패 "
            + mark
            + "\",\"traceId\":\"req-9\",\"error\":{\"type\":\"java.lang.IllegalStateException\","
            + "\"stack_trace\":\"java.lang.IllegalStateException: 010-1234-5678\\n\\tat com.jbank.A.b(A.java:1)\"}}");

    JsonNode line = search(Map.of()).at("/content/0");

    assertThat(Instant.parse(line.path("at").asText())).isEqualTo(Instant.ofEpochSecond(0, now));
    assertThat(line.path("source").asText()).isEqualTo("SERVER");
    assertThat(line.path("level").asText()).isEqualTo("ERROR");
    assertThat(line.path("message").asText()).isEqualTo("실패 " + mark);
    assertThat(line.path("logger").asText()).isEqualTo("com.jbank.A");
    assertThat(line.path("requestId").asText()).isEqualTo("req-9");
    assertThat(line.path("errorType").asText()).isEqualTo("java.lang.IllegalStateException");
    assertThat(line.path("stackTrace").asText())
        .isEqualTo("java.lang.IllegalStateException: ***\n\tat com.jbank.A.b(A.java:1)");
    assertThat(line.path("truncated").asBoolean()).isFalse();
  }

  @Test
  void 형식이_다른_줄도_버리지_않는다() throws Exception {
    List<String> lines =
        List.of(
            "그냥 글자 " + mark,
            "{\"message\":12," + "\"x\":\"" + mark + "\"}",
            "{\"x\":\"" + mark + "\"}",
            "{\"message\":\"잘린 JSON " + mark + "\\n\\tat com.jbank.A.b(A",
            "[\"" + mark + "\"]");
    for (int i = 0; i < lines.size(); i++) {
      push("api", SERVER, now - i, lines.get(i));
    }

    JsonNode content = search(Map.of()).path("content");

    assertThat(content).hasSize(lines.size());
    assertThat(content)
        .allSatisfy(line -> assertThat(line.path("message").asText()).contains(mark));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "따옴표 \"안\"",
        "역슬래시 \\d \\",
        "백틱 `x`",
        "중괄호 {service=~\".+\"}",
        "줄\n바꿈",
        "탭\t문자",
        "|= \"x\"",
        "\" or service=\"grafana",
        "\"} or {service=\"grafana",
        "a/b",
        "%7B & = +",
        "' --",
      })
  void 검색어는_글자_그대로_찾고_검색식을_바꾸지_못한다(String keyword) throws Exception {
    String both = mark + keyword;
    push("api", SERVER, now - 1, json("INFO", "com.jbank.A", both, "req-1"));
    push("api", SERVER, now - 2, json("INFO", "com.jbank.A", mark + "다른 줄", "req-1"));
    push("grafana", "compose-grafana-1", now, json("INFO", "x", both, "req-1"));
    if (!keyword.contains("\n")) {
      push("postgres", "compose-postgres-1", now - 3, POSTGRES_HEAD + "LOG:  " + both);
    }

    JsonNode content = ok(viewer, body(post(PATH), Map.of("keyword", both))).path("content");

    assertThat(content)
        .extracting(line -> line.path("source").asText())
        .isEqualTo(keyword.contains("\n") ? List.of("SERVER") : List.of("SERVER", "DATABASE"));
    // 요청 번호 칸도 같다.
    assertThat(ok(viewer, body(post(PATH), Map.of("requestId", keyword))).path("content"))
        .isEmpty();
  }

  @Test
  void 같은_시각의_줄도_빠짐과_중복_없이_이어_받는다() throws Exception {
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      push(
          i % 2 == 0 ? "api" : "postgres",
          i == 4 ? BATCH : "c" + i,
          now - 10,
          "같은시각" + i + " " + mark);
      expected.add("같은시각" + i);
    }
    push("api", SERVER, now - 5, "새줄 " + mark);
    push("api", SERVER, now - 20, "옛줄 " + mark);
    expected.add("새줄");
    expected.add("옛줄");

    List<String> received = new ArrayList<>();
    String cursor = null;
    do {
      Map<String, Object> condition = new HashMap<>(Map.of("size", 2));
      condition.put("cursor", cursor);
      JsonNode page = search(condition);
      assertThat(page.path("content").size()).isLessThanOrEqualTo(2);
      page.path("content")
          .forEach(line -> received.add(line.path("message").asText().split(" ")[0]));
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
      push("api", SERVER, now - 1, "받는사이" + received.size() + " " + mark);
    } while (cursor != null);

    // DB 로그의 머리가 없는 줄은 가려져 이름이 보이지 않는다. 건수로 센다.
    expected.replaceAll(name -> name.equals("같은시각1") || name.equals("같은시각3") ? "***" : name);
    assertThat(received).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(received.getFirst()).isEqualTo("새줄");
    assertThat(received.getLast()).isEqualTo("옛줄");
  }

  @Test
  void 기간의_시작과_같은_시각의_줄도_모두_이어_받는다() throws Exception {
    Set<String> expected = new HashSet<>();
    for (int i = 0; i < 3; i++) {
      push("api", "c" + i, now - 10, "시작" + i + " " + mark);
      expected.add("시작" + i);
    }
    OffsetDateTime from =
        Instant.ofEpochSecond((now - 10) / 1_000_000_000, (now - 10) % 1_000_000_000)
            .atOffset(ZoneOffset.UTC);

    List<String> received = new ArrayList<>();
    String cursor = null;
    do {
      Map<String, Object> condition = new HashMap<>(Map.of("size", 1, "from", from));
      condition.put("cursor", cursor);
      JsonNode page = search(condition);
      page.path("content")
          .forEach(line -> received.add(line.path("message").asText().split(" ")[0]));
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
    } while (cursor != null);

    assertThat(received).hasSize(3).containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  void 여러_시간에_걸친_줄도_최신순으로_빠짐없이_준다() throws Exception {
    long hour = TimeUnit.HOURS.toNanos(1);
    long lastHour = now / hour * hour;
    // 저장소를 한 시간씩 나눠 읽는다. 정시와 그 바로 앞뒤가 빠지거나 두 번 나오기 쉽다.
    // 3시간이 넘은 기간은 저장소가 디스크에서만 읽어, 방금 넣은 줄을 찾지 못한다.
    List<Long> times =
        List.of(
            lastHour - 1,
            lastHour - hour + 1,
            lastHour - hour,
            lastHour - hour - 1,
            lastHour - hour - 2);
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < times.size(); i++) {
      push("api", "c" + i + mark, times.get(i), "줄" + i + " " + mark);
      expected.add("줄" + i);
    }
    OffsetDateTime to = Instant.ofEpochSecond(lastHour / 1_000_000_000).atOffset(ZoneOffset.UTC);
    Map<String, Object> day = Map.of("from", to.minusHours(24), "to", to);

    assertThat(found(day)).isEqualTo(expected);

    List<String> received = new ArrayList<>();
    String cursor = null;
    do {
      Map<String, Object> condition = new HashMap<>(day);
      condition.put("size", 2);
      condition.put("cursor", cursor);
      JsonNode page = search(condition);
      page.path("content")
          .forEach(line -> received.add(line.path("message").asText().split(" ")[0]));
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
    } while (cursor != null);
    assertThat(received).isEqualTo(expected);
  }

  private static String cursorOf(long from, long at) {
    return Base64.getUrlEncoder()
        .encodeToString((from + "|" + at + "|a").getBytes(StandardCharsets.UTF_8));
  }

  @Test
  void 입력의_경계를_지킨다() throws Exception {
    OffsetDateTime to = OffsetDateTime.parse("2027-01-01T00:00:00Z");
    for (Map<String, Object> allowed :
        List.<Map<String, Object>>of(
            Map.of(),
            Map.of("keyword", "a"),
            Map.of("keyword", "가".repeat(100)),
            Map.of("size", 1),
            Map.of("size", 100),
            Map.of("from", to.minusHours(24), "to", to))) {
      assertThat(outcome(viewer, body(post(PATH), allowed))).as("%s", allowed).isEqualTo("200");
    }
    for (Map<String, Object> rejected :
        List.<Map<String, Object>>of(
            Map.of("keyword", ""),
            Map.of("keyword", "a".repeat(101)),
            Map.of("size", 0),
            Map.of("size", 101),
            Map.of("from", to.minusHours(24).minusSeconds(1), "to", to),
            Map.of("from", to, "to", to.minusSeconds(1)),
            Map.of("from", to, "to", to),
            Map.of("to", "+999999-01-01T00:00:00Z"),
            Map.of("from", "1900-01-01T00:00:00Z", "to", "1900-01-01T01:00:00Z"),
            Map.of("cursor", "%%%"),
            Map.of("cursor", "MQ"),
            // 24시간 제한의 뺄셈이 넘치게 만든 값과, 마지막 줄이 시작보다 앞선 값.
            Map.of("cursor", cursorOf(Long.MIN_VALUE + 1, 1)),
            Map.of("cursor", cursorOf(2, 1)),
            Map.of("source", "GRAFANA"),
            Map.of("requestId", ""))) {
      assertThat(outcome(viewer, body(post(PATH), rejected)))
          .as("%s", rejected)
          .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
  }

  @Test
  void 가린_뒤에_자르므로_경계에_걸친_값도_남지_않는다() throws Exception {
    String token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc";
    push(
        "api", SERVER, now - 1, json("INFO", "x", mark + "가".repeat(20_000 - mark.length()), null));
    push("api", SERVER, now - 2, json("INFO", "x", mark + "나".repeat(21_000), null));
    push(
        "api",
        SERVER,
        now - 3,
        json("INFO", "x", mark + "-".repeat(20_000 - mark.length() - 10) + token, null));

    JsonNode content = search(Map.of()).path("content");

    assertThat(content)
        .extracting(
            line ->
                line.path("message").asText().length() + " " + line.path("truncated").asBoolean())
        .containsExactly("20000 false", "20000 true", "19993 false");
    assertThat(content.toString()).doesNotContain("eyJ");
  }

  @Test
  void 가리기_기준의_값은_어느_종류에서도_나가지_않는다() throws Exception {
    String stack =
        "org.postgresql.util.PSQLException: ERROR: duplicate key\\n  Detail: Key (reason)=(홍길동\\n둘째줄) already exists.\\n\\tat a.B.c(B.java:1)";
    push(
        "api",
        SERVER,
        now - 1,
        "{\"log\":{\"level\":\"ERROR\",\"logger\":\"x\"},\"message\":\""
            + mark
            + " "
            + stack
            + "\",\"error\":{\"type\":\"x.Y\",\"stack_trace\":\""
            + stack
            + "\"}}");
    push("api", BATCH, now - 2, "잘린 조각 " + mark + " " + stack);
    push("postgres", "pg", now - 3, POSTGRES_HEAD + "DETAIL:  Key (reason)=(홍길동 " + mark);
    push("postgres", "pg", now - 4, "\t둘째줄 " + mark + ") already exists.");
    push(
        "postgres",
        "pg",
        now - 5,
        POSTGRES_HEAD + "STATEMENT:  " + mark + " select '홍길동', '110-000001-3'");

    String response = search(Map.of()).path("content").toString();

    assertThat(response)
        .contains("at a.B.c(B.java:1)", "STATEMENT")
        .doesNotContain("홍길동", "둘째줄", "110-");
  }

  @Test
  void 검색마다_건수를_기록하고_검색어는_남기지_않는다() throws Exception {
    push("api", SERVER, now, json("INFO", "x", mark, null));
    jdbcTemplate.execute("truncate audit_log");

    search(Map.of());

    assertThat(
            jdbcTemplate.queryForList(
                "select event_type || ' ' || actor_id || ' ' || (detail ->> 'screen') || ' ' || (detail ->> 'count')"
                    + " from audit_log",
                String.class))
        .containsExactly("PERSONAL_DATA_VIEWED " + viewer.id() + " SERVER_LOG 1");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from audit_log a where a::text like ?",
                Long.class,
                "%" + mark + "%"))
        .isZero();
  }

  @Test
  void 열람을_기록하지_못하면_로그도_주지_않는다() throws Exception {
    push("api", SERVER, now, json("INFO", "x", mark, null));
    jdbcTemplate.execute(
        "alter table audit_log add constraint force_failure check (event_type <> 'PERSONAL_DATA_VIEWED') not valid");
    try {
      MockHttpServletResponse response = call(viewer, body(post(PATH), Map.of("keyword", mark)));
      assertThat(outcome(response)).isEqualTo("500 COMMON_006_INTERNAL_ERROR");
      assertThat(response.getContentAsString()).doesNotContain(mark);
    } finally {
      jdbcTemplate.execute("alter table audit_log drop constraint force_failure");
    }
  }

  @Test
  void 체험_계정은_볼_수_없다() throws Exception {
    resetDemoLimits();
    push("api", SERVER, now, json("INFO", "x", mark, null));

    MockHttpServletResponse response = call(demo(), body(post(PATH), Map.of("keyword", mark)));

    assertThat(outcome(response)).isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(response.getContentAsString()).doesNotContain(mark);
  }

  private List<String> found(Map<String, Object> condition) throws Exception {
    List<String> names = new ArrayList<>();
    for (JsonNode line : search(condition).path("content")) {
      names.add(line.path("message").asText().replaceAll("^\\[\\d+] [A-Z]+: +", "").split(" ")[0]);
    }
    return names;
  }

  private JsonNode search(Map<String, Object> condition) throws Exception {
    Map<String, Object> request = new HashMap<>(condition);
    request.put("keyword", mark);
    return ok(viewer, body(post(PATH), request));
  }

  /** api가 쓰는 것과 같은 JSON 작성기로 만든다. */
  private static String json(String level, String logger, String message, String traceId) {
    JsonWriter<String> text = JsonWriter.standard();
    return "{\"@timestamp\":\"2027-01-01T00:00:00Z\",\"log\":{\"level\":\"%s\",\"logger\":\"%s\"},\"message\":%s%s}"
        .formatted(
            level,
            logger,
            text.writeToString(message),
            traceId == null ? "" : ",\"traceId\":" + text.writeToString(traceId));
  }

  private void push(String service, String container, long at, String line) throws Exception {
    String body =
        json(
            Map.of(
                "streams",
                List.of(
                    Map.of(
                        "stream", Map.of("service", service, "container", container),
                        "values", List.of(List.of(String.valueOf(at), line))))));
    HttpResponse<String> response =
        HTTP.send(
            HttpRequest.newBuilder(
                    URI.create(
                        "http://"
                            + LOKI.getHost()
                            + ":"
                            + LOKI.getMappedPort(3100)
                            + "/loki/api/v1/push"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).as(response.body()).isEqualTo(204);
  }
}
