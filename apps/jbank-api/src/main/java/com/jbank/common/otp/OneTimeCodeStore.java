package com.jbank.common.otp;

import java.security.SecureRandom;
import java.time.Duration;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;

/**
 * 6자리 인증번호를 Redis에 저장하고 실패 횟수를 세며 확인한다. 고액이체·가입 휴대폰 인증처럼 용도가 다르면 접두어를 달리한 인스턴스를 따로 만든다. 접두어가 같으면 한
 * 용도의 번호로 다른 용도를 인증할 수 있다.
 */
public class OneTimeCodeStore {

  private static final SecureRandom RANDOM = new SecureRandom();

  private final RedissonClient redissonClient;
  private final String keyPrefix;
  private final Duration expiry;
  private final int maxAttempts;

  public OneTimeCodeStore(
      RedissonClient redissonClient, String keyPrefix, Duration expiry, int maxAttempts) {
    this.redissonClient = redissonClient;
    this.keyPrefix = keyPrefix;
    this.expiry = expiry;
    this.maxAttempts = maxAttempts;
  }

  /** 새 번호를 만들어 저장한다. 같은 대상에 다시 부르면 이전 번호와 실패 횟수는 사라진다. */
  public String issue(String subject) {
    String code = String.format("%06d", RANDOM.nextInt(1_000_000));
    redissonClient.getBucket(codeKey(subject)).set(code, expiry);
    redissonClient.getAtomicLong(failureKey(subject)).delete();
    return code;
  }

  public Result verify(String subject, String input) {
    RBucket<String> bucket = redissonClient.getBucket(codeKey(subject));
    String stored = bucket.get();
    if (stored == null) {
      return Result.EXPIRED;
    }
    if (stored.equals(input)) {
      bucket.delete();
      redissonClient.getAtomicLong(failureKey(subject)).delete();
      return Result.MATCH;
    }

    RAtomicLong failures = redissonClient.getAtomicLong(failureKey(subject));
    long count = failures.incrementAndGet();
    if (count == 1) {
      failures.expire(expiry);
    }
    return count >= maxAttempts ? Result.LIMIT_EXCEEDED : Result.MISMATCH;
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
    EXPIRED
  }
}
