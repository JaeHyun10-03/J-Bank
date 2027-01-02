package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jbank.auth.domain.OperatorRole;
import com.sun.net.httpserver.HttpServer;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 로그 저장소가 꺼지거나 느리거나 망가졌을 때(REQ-07·08). */
class ServerLogFailureIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String PATH = "/api/v1/admin/server-logs/search";
  private static final String EMPTY = "{\"data\":{\"result\":[]}}";
  private static final String UNAVAILABLE = "503 COMMON_011_SERVICE_UNAVAILABLE";

  private static HttpServer server;
  private static final AtomicInteger CALLS = new AtomicInteger();
  private static volatile int status;
  private static volatile String responseBody;
  private static volatile boolean slowBody;
  private static volatile CountDownLatch gate;
  private static volatile long delayMillis;

  @Autowired private HikariDataSource dataSource;

  private Session viewer;

  @DynamicPropertySource
  static void fakeLoki(DynamicPropertyRegistry registry) {
    registry.add(
        "jbank.server-log.loki-url", () -> "http://localhost:" + server.getAddress().getPort());
  }

  @BeforeAll
  static void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    server.createContext(
        "/",
        exchange -> {
          CALLS.incrementAndGet();
          exchange.getRequestBody().readAllBytes();
          byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
          try {
            Thread.sleep(delayMillis);
            if (!slowBody) {
              gate.await();
            }
            exchange.sendResponseHeaders(status, body.length);
            if (slowBody) {
              exchange.getResponseBody().write(body, 0, 1);
              exchange.getResponseBody().flush();
              gate.await();
            }
            exchange
                .getResponseBody()
                .write(body, slowBody ? 1 : 0, body.length - (slowBody ? 1 : 0));
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } finally {
            exchange.close();
          }
        });
    server.start();
  }

  @AfterAll
  static void stop() {
    server.stop(0);
  }

  @BeforeEach
  void reset() throws Exception {
    viewer = operator(OperatorRole.VIEWER);
    CALLS.set(0);
    status = 200;
    responseBody = EMPTY;
    slowBody = false;
    gate = new CountDownLatch(0);
    delayMillis = 0;
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "500 | 오류",
        "400 | 오류",
        "302 | 이동",
        "200 | {\"data\":",
        "200 | {}",
        "200 | 글자",
        "200 | {\"data\":{\"result\":[{\"stream\":{},\"values\":[[\"시각아님\",\"x\"]]}]}}",
      })
  void 오류와_해석할_수_없는_응답은_503이고_다시_부르지_않는다(int code, String body) throws Exception {
    status = code;
    responseBody = body;

    assertThat(search()).isEqualTo(UNAVAILABLE);
    assertThat(CALLS).hasValue(1);

    status = 200;
    responseBody = EMPTY;
    assertThat(search()).isEqualTo("200");
  }

  @ParameterizedTest
  @CsvSource({"false", "true"})
  void 답이_없거나_본문이_끝나지_않으면_5초에_끊고_그동안_DB_커넥션을_잡지_않는다(boolean bodyIsSlow) throws Exception {
    slowBody = bodyIsSlow;
    gate = new CountDownLatch(1);
    long startedAt = System.nanoTime();
    CompletableFuture<String> first = searchAsync();
    CompletableFuture<String> second = searchAsync();
    awaitCalls(2);

    assertThat(dataSource.getHikariPoolMXBean().getActiveConnections()).isZero();
    assertThat(search()).isEqualTo("429 COMMON_010_TOO_MANY_REQUESTS");
    // 다른 기능은 그대로 동작한다.
    assertThat(outcome(viewer, get("/api/v1/admin/summary"))).isEqualTo("200");
    assertThat(CALLS).hasValue(2);

    assertThat(List.of(first.get(8, TimeUnit.SECONDS), second.get(8, TimeUnit.SECONDS)))
        .containsOnly(UNAVAILABLE);
    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt))
        .isBetween(4_500L, 6_500L);
    gate.countDown();
    slowBody = false;
    // 두 자리가 모두 돌아왔다.
    gate = new CountDownLatch(1);
    List<CompletableFuture<String>> next = new ArrayList<>(List.of(searchAsync(), searchAsync()));
    awaitCalls(4);
    gate.countDown();
    for (CompletableFuture<String> result : next) {
      assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo("200");
    }
  }

  @Test
  void 나눠_읽는_시간을_모두_합쳐_5초에_끊는다() throws Exception {
    delayMillis = 400;
    OffsetDateTime to = OffsetDateTime.parse("2027-01-01T00:00:00Z");
    long startedAt = System.nanoTime();

    assertThat(outcome(viewer, body(post(PATH), Map.of("from", to.minusHours(24), "to", to))))
        .isEqualTo(UNAVAILABLE);

    assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt))
        .isBetween(4_500L, 6_500L);
    assertThat(CALLS).hasValueBetween(2, 23);
  }

  private void awaitCalls(int expected) throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
    while (CALLS.get() < expected && System.nanoTime() < deadline) {
      Thread.sleep(20);
    }
    assertThat(CALLS).hasValue(expected);
  }

  private CompletableFuture<String> searchAsync() {
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return search();
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        },
        Executors.newSingleThreadExecutor());
  }

  private String search() throws Exception {
    return outcome(viewer, body(post(PATH), Map.of()));
  }
}
