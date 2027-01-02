package com.jbank.scheduled.service;

import com.jbank.common.crypto.HmacKeyHolder;
import com.jbank.common.crypto.HmacSha256;
import com.jbank.common.otp.OneTimeCodeStore;
import java.time.Duration;
import java.util.Optional;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 고액 예약이체의 인증번호. 임계금액·유효시간·실패 한도·데모 표시는 즉시 이체의 2차 인증 설정을 함께 쓴다. */
@Component
public class ScheduledTransferOtp {

  private static final Logger log = LoggerFactory.getLogger(ScheduledTransferOtp.class);
  // 만료는 예약 행의 시각 하나로 판단한다. Redis가 먼저 지워지면 유효한 예약의 정답이 거절되므로 더 오래 둔다.
  private static final Duration REDIS_MARGIN = Duration.ofMinutes(1);

  private final OneTimeCodeStore store;
  private final Duration expiry;
  private final boolean demoExpose;

  public ScheduledTransferOtp(
      RedissonClient redissonClient,
      @Value("${jbank.transfer.otp.expiry-minutes:3}") long expiryMinutes,
      @Value("${jbank.transfer.otp.max-attempts:5}") int maxAttempts,
      @Value("${jbank.transfer.otp.demo-expose:false}") boolean demoExpose) {
    this.expiry = Duration.ofMinutes(expiryMinutes);
    this.demoExpose = demoExpose;
    this.store =
        new OneTimeCodeStore(
            redissonClient,
            "scheduled:otp",
            expiry.plus(REDIS_MARGIN),
            maxAttempts,
            (id, code) ->
                HmacSha256.hash("scheduled-otp:" + id + ":" + code, HmacKeyHolder.getKey()));
  }

  public Duration expiry() {
    return expiry;
  }

  /** 새 번호를 만든다. 데모 설정을 켠 환경에서만 화면에 보여줄 번호를 돌려준다. */
  public Optional<String> issue(Long scheduledTransferId) {
    String code = store.issue(String.valueOf(scheduledTransferId));
    log.info("예약이체 인증번호 발급: scheduledTransferId={}", scheduledTransferId);
    return demoExpose ? Optional.of(code) : Optional.empty();
  }

  public OneTimeCodeStore.Result verify(Long scheduledTransferId, String input) {
    return store.verify(String.valueOf(scheduledTransferId), input);
  }
}
