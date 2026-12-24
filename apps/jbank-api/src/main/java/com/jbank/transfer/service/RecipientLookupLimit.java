package com.jbank.transfer.service;

import com.jbank.common.ratelimit.FixedWindowRateLimiter;
import com.jbank.global.exception.ErrorCode;
import com.jbank.transfer.domain.TransactionException;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * 계좌번호로 남의 이름이나 계좌 존재를 알아낼 수 있는 요청의 횟수를 고객별로 묶어 센다. 예금주 조회와 예약이체 등록이 함께 쓴다 — 따로 세면 한쪽 한도를 다 쓴 뒤 다른
 * 쪽으로 계속 확인할 수 있다.
 */
@Component
public class RecipientLookupLimit {

  private static final int MAX_LOOKUPS = 30;
  private static final Duration WINDOW = Duration.ofMinutes(10);

  private final FixedWindowRateLimiter rateLimiter;

  public RecipientLookupLimit(FixedWindowRateLimiter rateLimiter) {
    this.rateLimiter = rateLimiter;
  }

  /** 결과를 알려주기 전에 부른다. 실패할 요청도 횟수에 들어가야 한다. */
  public void acquire(Long customerId) {
    if (!rateLimiter.tryAcquire("recipient-lookup:" + customerId, MAX_LOOKUPS, WINDOW)) {
      throw new TransactionException(ErrorCode.COMMON_008_TOO_MANY_REQUESTS);
    }
  }
}
