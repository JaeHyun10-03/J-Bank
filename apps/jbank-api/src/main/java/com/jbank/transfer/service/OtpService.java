package com.jbank.transfer.service;

import com.jbank.common.otp.OneTimeCodeStore;
import java.time.Duration;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 임계금액 초과 이체의 2차 인증(FR-AUTH-003)에 쓰는 OTP를 발급·검증한다. 실제 SMS는 보내지 않는다. */
@Component
public class OtpService {

  private static final Logger log = LoggerFactory.getLogger(OtpService.class);
  private static final String KEY_PREFIX = "transfer:otp";

  private final OneTimeCodeStore store;

  public OtpService(
      RedissonClient redissonClient,
      @Value("${jbank.transfer.otp.expiry-minutes:3}") long expiryMinutes,
      @Value("${jbank.transfer.otp.max-attempts:5}") int maxAttempts) {
    this.store =
        new OneTimeCodeStore(
            redissonClient, KEY_PREFIX, Duration.ofMinutes(expiryMinutes), maxAttempts);
  }

  public String issue(Long transactionId) {
    String code = store.issue(String.valueOf(transactionId));
    // 코드는 어떤 로그 수준에서도 남기지 않는다. 로그는 Loki로 모여 여러 사람이 보므로, 코드가 있으면 로그를 보는
    // 사람이 남의 이체를 인증할 수 있다.
    log.info("OTP 발급: transactionId={}", transactionId);
    return code;
  }

  public OneTimeCodeStore.Result verify(Long transactionId, String inputCode) {
    return store.verify(String.valueOf(transactionId), inputCode);
  }
}
