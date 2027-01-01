package com.jbank.admin.log;

import com.jbank.admin.dto.ServerLogLine;
import com.jbank.admin.dto.ServerLogSearchRequest;
import com.jbank.admin.service.PersonalDataAccess;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.CursorPage;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 서버 로그 검색. 가린 값만 이 패키지 밖으로 나간다. */
@Service
public class ServerLogService {

  private static final long DEFAULT_RANGE = TimeUnit.HOURS.toNanos(1);
  private static final long MAX_RANGE = TimeUnit.HOURS.toNanos(24);

  // 저장소의 메모리 상한이 작다(192MiB). 검색이 몰려 저장소가 죽으면 로그 수집까지 끊긴다.
  private static final int MAX_CONCURRENT = 2;

  private final Semaphore permits = new Semaphore(MAX_CONCURRENT);

  // 가리기 전의 줄로 지문을 만들므로, 커서를 받은 쪽에서 원래 값을 대입해 맞혀 볼 수 없게 열쇠를 쓴다.
  // 재시작하면 바뀐다. 그때는 같은 시각의 줄만 한 번 더 나올 수 있다.
  private final SecretKeySpec fingerprintKey;

  private final LokiClient lokiClient;
  private final LogLineParser parser;
  private final PersonalDataAccess personalDataAccess;
  private final TransactionTemplate transactionTemplate;
  private final Clock clock;

  public ServerLogService(
      LokiClient lokiClient,
      LogLineParser parser,
      PersonalDataAccess personalDataAccess,
      TransactionTemplate transactionTemplate,
      Clock clock) {
    this.lokiClient = lokiClient;
    this.parser = parser;
    this.personalDataAccess = personalDataAccess;
    this.transactionTemplate = transactionTemplate;
    this.clock = clock;
    byte[] key = new byte[32];
    new SecureRandom().nextBytes(key);
    this.fingerprintKey = new SecretKeySpec(key, "HmacSHA256");
  }

  // 트랜잭션을 걸지 않는다. 저장소를 기다리는 동안 DB 커넥션을 잡으면 느린 저장소가 고객 API까지 막는다.
  public CursorPage<ServerLogLine> search(ServerLogSearchRequest request, OperatorViewer viewer) {
    CursorPage<ServerLogLine> page = read(request);
    // 열람을 기록하지 못하면 예외가 나서 로그도 나가지 않는다.
    return transactionTemplate.execute(
        status ->
            personalDataAccess.list(
                viewer,
                "SERVER_LOG",
                page,
                line -> {
                  // 체험 계정은 보안 설정이 막는다. 그 설정이 잘못돼도 로그를 주지 않는다.
                  throw new DomainException(ErrorCode.COMMON_003_FORBIDDEN);
                }));
  }

  private CursorPage<ServerLogLine> read(ServerLogSearchRequest request) {
    LogCursor cursor = LogCursor.parse(request.cursor());
    long to = request.to() == null ? nanos(OffsetDateTime.now(clock)) : nanos(request.to());
    long from;
    if (request.from() != null) {
      from = nanos(request.from());
    } else {
      from = cursor == null ? to - DEFAULT_RANGE : cursor.from();
    }
    Set<String> seen = Set.of();
    if (cursor != null) {
      // 마지막 줄과 같은 시각의 줄이 더 있을 수 있어 그 시각부터 다시 읽고 이미 준 줄을 뺀다.
      to = Math.min(to, cursor.at() + 1);
      seen = cursor.seen();
    }
    if (from >= to || to - from > MAX_RANGE) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "조회 기간은 시작이 끝보다 빠르고 24시간 이내여야 합니다");
    }

    int size = request.sizeOrDefault();
    List<RawLogLine> rows =
        findNewest(
            LokiQuery.of(
                request.source(), request.minimumLevel(), request.requestId(), request.keyword()),
            from,
            to,
            seen.size() + size + 1);
    Set<String> alreadyGiven = seen;
    List<RawLogLine> remaining =
        rows.stream()
            .filter(
                row ->
                    cursor == null
                        || row.at() != cursor.at()
                        || !alreadyGiven.contains(fingerprint(row)))
            .sorted(Comparator.comparingLong(RawLogLine::at).reversed())
            .toList();
    boolean hasNext = remaining.size() > size;
    List<RawLogLine> page = hasNext ? remaining.subList(0, size) : remaining;
    return new CursorPage<>(
        page.stream().map(parser::parse).toList(),
        hasNext ? next(from, page, cursor).encode() : null);
  }

  private LogCursor next(long from, List<RawLogLine> page, LogCursor previous) {
    long at = page.getLast().at();
    Set<String> seen = new HashSet<>();
    if (previous != null && previous.at() == at) {
      seen.addAll(previous.seen());
    }
    page.stream().filter(row -> row.at() == at).map(this::fingerprint).forEach(seen::add);
    return new LogCursor(from, at, seen);
  }

  private List<RawLogLine> findNewest(String query, long from, long to, int limit) {
    if (!permits.tryAcquire()) {
      throw new DomainException(
          ErrorCode.COMMON_010_TOO_MANY_REQUESTS, "다른 로그 검색이 진행 중입니다. 잠시 뒤 다시 시도해주세요");
    }
    try {
      return lokiClient.findNewest(query, from, to, limit);
    } finally {
      permits.release();
    }
  }

  private String fingerprint(RawLogLine row) {
    try {
      Mac mac = Mac.getInstance(fingerprintKey.getAlgorithm());
      mac.init(fingerprintKey);
      byte[] hash =
          mac.doFinal((row.container() + "\n" + row.line()).getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  private static long nanos(OffsetDateTime time) {
    Instant instant = time.toInstant();
    try {
      long nanos =
          Math.addExact(
              Math.multiplyExact(instant.getEpochSecond(), 1_000_000_000L), instant.getNano());
      if (nanos >= MAX_RANGE) {
        return nanos;
      }
    } catch (ArithmeticException e) {
      // 나노초로 나타낼 수 없는 먼 시각. 아래에서 같은 안내로 거절한다.
    }
    throw new DomainException(ErrorCode.COMMON_001_VALIDATION_FAILED, "조회 기간을 확인해주세요");
  }
}
