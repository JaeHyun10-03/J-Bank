package com.jbank.common.otp;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;
import java.util.function.BinaryOperator;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;

/**
 * 6자리 인증번호를 Redis에 저장하고 실패 횟수를 세며 확인한다. 고액이체·가입 휴대폰 인증처럼 용도가 다르면 접두어를 달리한 인스턴스를 따로 만든다. 접두어가 같으면 한
 * 용도의 번호로 다른 용도를 인증할 수 있다.
 */
public class OneTimeCodeStore {

  private static final SecureRandom RANDOM = new SecureRandom();

  // 읽기·비교·횟수 증가를 나누면 동시에 보낸 요청이 모두 증가 전 값을 보고 한도를 넘겨 비교한다. Redis는 스크립트를
  // 한 번에 하나씩 실행하므로 한 덩어리로 묶는다. 횟수의 유효시간은 번호와 같게 맞춘다.
  // 맞은 번호는 지우지 않고 썼다는 표시로 바꾼다. 지우면 거의 동시에 온 같은 정답이 만료로 보여, 첫 요청이
  // 완료하려던 이체를 뒤 요청이 취소한다.
  private static final String VERIFY_SCRIPT =
      """
      local stored = redis.call('GET', KEYS[1])
      if not stored then
        return 0
      end
      if stored == 'used' then
        return 4
      end
      if stored == ARGV[1] then
        redis.call('SET', KEYS[1], 'used', 'KEEPTTL')
        redis.call('DEL', KEYS[2])
        return 1
      end
      local failures = redis.call('INCR', KEYS[2])
      if failures >= tonumber(ARGV[2]) then
        redis.call('DEL', KEYS[1], KEYS[2])
        return 3
      end
      redis.call('PEXPIRE', KEYS[2], redis.call('PTTL', KEYS[1]))
      return 2
      """;

  private final RedissonClient redissonClient;
  private final String keyPrefix;
  private final Duration expiry;
  private final int maxAttempts;
  private final BinaryOperator<String> encoder;

  public OneTimeCodeStore(
      RedissonClient redissonClient, String keyPrefix, Duration expiry, int maxAttempts) {
    this(redissonClient, keyPrefix, expiry, maxAttempts, (subject, code) -> code);
  }

  /**
   * @param encoder 대상과 번호를 받아 저장·비교할 값을 만든다. 번호 원문을 Redis에 남기지 않을 때 쓴다.
   */
  public OneTimeCodeStore(
      RedissonClient redissonClient,
      String keyPrefix,
      Duration expiry,
      int maxAttempts,
      BinaryOperator<String> encoder) {
    this.redissonClient = redissonClient;
    this.keyPrefix = keyPrefix;
    this.expiry = expiry;
    this.maxAttempts = maxAttempts;
    this.encoder = encoder;
  }

  /** 새 번호를 만들어 저장한다. 같은 대상에 다시 부르면 이전 번호와 실패 횟수는 사라진다. */
  public String issue(String subject) {
    String code = String.format("%06d", RANDOM.nextInt(1_000_000));
    // 이전 실패 횟수를 먼저 지운다. 나중에 지우면 새 번호에 이미 쌓인 실패까지 지울 수 있다.
    redissonClient.getAtomicLong(failureKey(subject)).delete();
    redissonClient
        .<String>getBucket(codeKey(subject), StringCodec.INSTANCE)
        .set(encoder.apply(subject, code), expiry);
    return code;
  }

  /**
   * 한도만큼 틀리면 번호를 폐기한다. 그 뒤에는 정답을 넣어도 EXPIRED다. LIMIT_EXCEEDED는 폐기한 요청 하나에만 돌아간다. MATCH도 하나뿐이고, 그 뒤
   * 유효시간 안의 요청은 ALREADY_USED다.
   */
  public Result verify(String subject, String input) {
    Long outcome =
        script()
            .eval(
                RScript.Mode.READ_WRITE,
                VERIFY_SCRIPT,
                RScript.ReturnType.INTEGER,
                List.of(codeKey(subject), failureKey(subject)),
                encoder.apply(subject, input),
                String.valueOf(maxAttempts));
    return switch (outcome.intValue()) {
      case 1 -> Result.MATCH;
      case 2 -> Result.MISMATCH;
      case 3 -> Result.LIMIT_EXCEEDED;
      case 4 -> Result.ALREADY_USED;
      default -> Result.EXPIRED;
    };
  }

  /** 번호를 쓸 수 없게 만든다. 이미 없으면 아무 일도 하지 않는다. */
  public void discard(String subject) {
    redissonClient.getKeys().delete(codeKey(subject), failureKey(subject));
  }

  private RScript script() {
    return redissonClient.getScript(StringCodec.INSTANCE);
  }

  private String codeKey(String subject) {
    return keyPrefix + ":" + subject;
  }

  private String failureKey(String subject) {
    return keyPrefix + "-failures:" + subject;
  }

  public enum Result {
    MATCH,
    MISMATCH,
    LIMIT_EXCEEDED,
    /** 다른 요청이 이미 맞는 번호로 통과했다. 그 요청의 처리는 아직 끝나지 않았을 수 있다. */
    ALREADY_USED,
    EXPIRED
  }
}
