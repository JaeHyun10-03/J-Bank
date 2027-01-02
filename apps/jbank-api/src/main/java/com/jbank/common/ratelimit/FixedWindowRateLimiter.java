package com.jbank.common.ratelimit;

import java.time.Duration;
import java.util.List;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.stereotype.Component;

/** 첫 요청부터 정해진 시간 동안의 횟수를 Redis에서 센다. 서버가 여러 대여도 합쳐서 센다. Redis에 닿지 못하면 예외가 나고, 허용으로 넘어가지 않는다. */
@Component
public class FixedWindowRateLimiter {

  // 증가와 유효시간 설정을 나누면 그 사이에 서버가 멈췄을 때 만료되지 않는 횟수가 남는다.
  private static final String ACQUIRE_SCRIPT =
      """
      local count = redis.call('INCR', KEYS[1])
      if count == 1 then
        redis.call('PEXPIRE', KEYS[1], ARGV[1])
      end
      return count
      """;

  private final RedissonClient redissonClient;

  public FixedWindowRateLimiter(RedissonClient redissonClient) {
    this.redissonClient = redissonClient;
  }

  /** 한도 안이면 true. 한도를 넘긴 요청은 시간을 늘리지 않는다. */
  public boolean tryAcquire(String key, int limit, Duration window) {
    Long count =
        redissonClient
            .getScript(StringCodec.INSTANCE)
            .eval(
                RScript.Mode.READ_WRITE,
                ACQUIRE_SCRIPT,
                RScript.ReturnType.INTEGER,
                List.of("rate:" + key),
                String.valueOf(window.toMillis()));
    return count <= limit;
  }
}
