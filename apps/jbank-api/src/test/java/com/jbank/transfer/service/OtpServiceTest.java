package com.jbank.transfer.service;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.jbank.common.otp.OneTimeCodeStore;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.redisson.config.Config;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.GenericContainer;

@ExtendWith(OutputCaptureExtension.class)
class OtpServiceTest {

  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);
  static final AtomicLong TRANSACTION_ID_SEQUENCE = new AtomicLong();

  static RedissonClient redissonClient;

  @BeforeAll
  static void startRedis() {
    REDIS.start();
    Config config = new Config();
    config
        .useSingleServer()
        .setAddress("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
    redissonClient = Redisson.create(config);
  }

  @AfterAll
  static void shutdown() {
    redissonClient.shutdown();
    REDIS.stop();
  }

  private final OtpService otpService = new OtpService(redissonClient, 3, 3);

  @Test
  void 발급한_코드로_검증하면_MATCH를_반환한다() {
    Long transactionId = nextTransactionId();
    String code = otpService.issue(transactionId);

    assertThat(otpService.verify(transactionId, code)).isEqualTo(OneTimeCodeStore.Result.MATCH);
  }

  @Test
  void 발급한_적_없는_거래는_EXPIRED를_반환한다() {
    Long transactionId = nextTransactionId();

    assertThat(otpService.verify(transactionId, "000000"))
        .isEqualTo(OneTimeCodeStore.Result.EXPIRED);
  }

  @Test
  void 검증에_성공한_번호는_다시_쓸_수_없고_만료와_구분된다() {
    Long transactionId = nextTransactionId();
    String code = otpService.issue(transactionId);
    otpService.verify(transactionId, code);

    assertThat(otpService.verify(transactionId, code))
        .isEqualTo(OneTimeCodeStore.Result.ALREADY_USED);
    assertThat(otpService.verify(transactionId, "used"))
        .isEqualTo(OneTimeCodeStore.Result.ALREADY_USED);
    // 표시가 영원히 남지 않게 번호의 유효시간을 물려받는다.
    assertThat(redissonClient.getBucket("transfer:otp:" + transactionId).remainTimeToLive())
        .isBetween(1L, 180_000L);
  }

  @Test
  void 한도_미만의_불일치는_MISMATCH를_반환한다() {
    Long transactionId = nextTransactionId();
    otpService.issue(transactionId);

    assertThat(otpService.verify(transactionId, "wrong-1"))
        .isEqualTo(OneTimeCodeStore.Result.MISMATCH);
    assertThat(otpService.verify(transactionId, "wrong-2"))
        .isEqualTo(OneTimeCodeStore.Result.MISMATCH);
  }

  @Test
  void 실패_횟수가_한도에_도달하면_LIMIT_EXCEEDED를_반환한다() {
    Long transactionId = nextTransactionId();
    otpService.issue(transactionId);

    otpService.verify(transactionId, "wrong-1");
    otpService.verify(transactionId, "wrong-2");
    OneTimeCodeStore.Result third = otpService.verify(transactionId, "wrong-3");

    assertThat(third).isEqualTo(OneTimeCodeStore.Result.LIMIT_EXCEEDED);
  }

  @Test
  void 발급한_번호는_DEBUG_로그에도_남지_않고_거래ID만_남는다(CapturedOutput output) {
    Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    Level before = root.getLevel();
    root.setLevel(Level.DEBUG);
    Long transactionId = nextTransactionId();
    try {
      otpService.issue(transactionId);
    } finally {
      root.setLevel(before);
    }

    String stored =
        redissonClient
            .<String>getBucket("transfer:otp:" + transactionId, StringCodec.INSTANCE)
            .get();
    assertThat(stored).matches("\\d{6}");
    assertThat(output.getAll())
        .contains("OTP 발급: transactionId=" + transactionId)
        .doesNotContain("code=")
        .doesNotContainPattern("(?<![0-9A-Za-z.])" + stored + "(?![0-9A-Za-z])");
  }

  private Long nextTransactionId() {
    return TRANSACTION_ID_SEQUENCE.incrementAndGet();
  }
}
