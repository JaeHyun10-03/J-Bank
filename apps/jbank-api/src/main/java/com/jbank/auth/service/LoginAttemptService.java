package com.jbank.auth.service;

import java.time.Duration;
import org.redisson.api.RAtomicLong;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Component;

/** 로그인 연속 실패 5회 초과 시 30분 잠금(API설계 4절, FR-AUTH-001). */
@Component
public class LoginAttemptService {

  static final int MAX_ATTEMPTS = 5;
  private static final Duration LOCK_DURATION = Duration.ofMinutes(30);

  /** 로그인 주체. 로그인ID 문자열이 같아도 고객의 실패가 운영자를 잠그지 않도록 키를 나눈다. */
  public enum Subject {
    CUSTOMER("auth:login-failures:"),
    OPERATOR("auth:operator-login-failures:");

    private final String keyPrefix;

    Subject(String keyPrefix) {
      this.keyPrefix = keyPrefix;
    }
  }

  private final RedissonClient redissonClient;

  public LoginAttemptService(RedissonClient redissonClient) {
    this.redissonClient = redissonClient;
  }

  public boolean isLocked(String loginId) {
    return isLocked(Subject.CUSTOMER, loginId);
  }

  public long recordFailure(String loginId) {
    return recordFailure(Subject.CUSTOMER, loginId);
  }

  public void reset(String loginId) {
    reset(Subject.CUSTOMER, loginId);
  }

  public boolean isLocked(Subject subject, String loginId) {
    RAtomicLong counter = counterOf(subject, loginId);
    return counter.isExists() && counter.get() >= MAX_ATTEMPTS;
  }

  /**
   * @return 첫 실패부터 이번까지의 횟수
   */
  public long recordFailure(Subject subject, String loginId) {
    RAtomicLong counter = counterOf(subject, loginId);
    long count = counter.incrementAndGet();
    if (count == 1) {
      counter.expire(LOCK_DURATION);
    }
    return count;
  }

  public void reset(Subject subject, String loginId) {
    counterOf(subject, loginId).delete();
  }

  private RAtomicLong counterOf(Subject subject, String loginId) {
    return redissonClient.getAtomicLong(subject.keyPrefix + loginId);
  }
}
