package com.jbank.admin.log;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 로그 저장소(Loki, ADR 0014)에서 읽는다. 꺼져 있을 수 있는 서비스라 어떤 실패도 503 하나로 알린다. */
@Component
public class LokiClient {

  private static final Logger log = LoggerFactory.getLogger(LokiClient.class);

  // 첫 연결부터 마지막 본문을 다 받을 때까지. 느린 저장소가 요청 스레드를 오래 잡지 못하게 한다.
  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private static final long HOUR = Duration.ofHours(1).toNanos();

  private final String baseUrl;
  private final ObjectMapper objectMapper;
  private final HttpClient httpClient =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(TIMEOUT).build();

  public LokiClient(
      @Value("${jbank.server-log.loki-url:}") String baseUrl, ObjectMapper objectMapper) {
    this.baseUrl = baseUrl;
    this.objectMapper = objectMapper;
  }

  /**
   * 시각이 최신인 limit줄까지 읽는다. 다시 시도하지 않는다. 느려서 실패한 저장소에 부담을 더하지 않기 위해서다.
   *
   * <p>최신 쪽부터 한 시간씩 나눠 찾고, 다 채우면 멈춘다. 긴 기간을 한 번에 맡기면 Loki가 한 시간 단위로 쪼개 동시에 찾다가 줄 수를 채운 뒤 나머지를
   * 취소하는데, 취소된 작업자가 다시 붙을 때까지 다음 검색이 몇 초씩 기다린다.
   *
   * @param from 포함(에포크 나노초)
   * @param to 포함하지 않음(에포크 나노초)
   */
  List<RawLogLine> findNewest(String query, long from, long to, int limit) {
    if (baseUrl.isBlank()) {
      throw unavailable("주소 없음");
    }
    long deadline = System.nanoTime() + TIMEOUT.toNanos();
    List<RawLogLine> lines = new ArrayList<>();
    for (long end = to; end > from && lines.size() < limit; ) {
      // Loki가 쪼개는 경계(정시)에 맞춰야 한 번이 더 쪼개지지 않는다.
      long start = Math.max(from, (end - 1) / HOUR * HOUR);
      lines.addAll(find(query, start, end, limit - lines.size(), deadline));
      end = start;
    }
    return lines;
  }

  private List<RawLogLine> find(String query, long from, long to, int limit, long deadline) {
    // 검색어가 저장소의 접속 기록에 남지 않게 본문으로 보낸다.
    String form =
        Map.of(
                "query", query,
                "start", String.valueOf(from),
                "end", String.valueOf(to),
                "limit", String.valueOf(limit),
                "direction", "backward")
            .entrySet()
            .stream()
            .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
    HttpResponse<String> response = send(form, deadline);
    if (response.statusCode() != 200) {
      throw unavailable("응답 " + response.statusCode());
    }
    return parse(response.body());
  }

  private HttpResponse<String> send(String form, long deadline) {
    CompletableFuture<HttpResponse<String>> future = null;
    try {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create(baseUrl + "/loki/api/v1/query_range"))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(form))
              .build();
      future =
          httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return future.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      // 연결을 끊으면 저장소도 검색을 멈춘다.
      future.cancel(true);
      throw unavailable("시간 초과");
    } catch (ExecutionException e) {
      throw unavailable(e.getCause().getClass().getSimpleName());
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw unavailable("중단");
    } catch (IllegalArgumentException e) {
      throw unavailable("잘못된 주소");
    }
  }

  private List<RawLogLine> parse(String body) {
    try {
      JsonNode result = objectMapper.readTree(body).at("/data/result");
      if (!result.isArray()) {
        throw unavailable("알 수 없는 응답");
      }
      List<RawLogLine> lines = new ArrayList<>();
      for (JsonNode stream : result) {
        String service = stream.at("/stream/service").asText();
        String container = stream.at("/stream/container").asText();
        for (JsonNode value : stream.path("values")) {
          lines.add(
              new RawLogLine(
                  Long.parseLong(value.path(0).asText()),
                  service,
                  container,
                  value.path(1).asText()));
        }
      }
      return lines;
    } catch (IOException | NumberFormatException e) {
      throw unavailable("알 수 없는 응답");
    }
  }

  private static DomainException unavailable(String reason) {
    log.warn("로그 저장소를 조회하지 못함: {}", reason);
    return new DomainException(
        ErrorCode.COMMON_011_SERVICE_UNAVAILABLE, "로그를 불러올 수 없습니다. 로그 수집이 꺼져 있을 수 있습니다");
  }
}
