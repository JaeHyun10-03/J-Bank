package com.jbank.customer.service;

import com.jbank.common.crypto.HmacKeyHolder;
import com.jbank.common.crypto.HmacSha256;
import com.jbank.common.otp.OneTimeCodeStore;
import com.jbank.common.ratelimit.FixedWindowRateLimiter;
import com.jbank.customer.domain.CustomerException;
import com.jbank.customer.domain.PhoneNumber;
import com.jbank.customer.dto.PhoneVerificationResponse;
import com.jbank.global.exception.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.redisson.api.RBucket;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.RedisException;
import org.redisson.client.codec.StringCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 가입 전 휴대폰 인증. 로그인 전이라 상태를 Redis에만 둔다. 휴대폰번호와 인증번호는 서버 키 HMAC으로만 저장한다 — 단순 해시는 경우의 수가 적어 모두 대입하면 바로
 * 알아낼 수 있다. 이미 가입한 번호인지는 어떤 응답으로도 알려주지 않는다.
 */
@Service
public class PhoneVerificationService {

  private static final Logger log = LoggerFactory.getLogger(PhoneVerificationService.class);

  private static final Duration CODE_TTL = Duration.ofMinutes(3);
  private static final int MAX_ATTEMPTS = 5;
  private static final Duration RESEND_INTERVAL = Duration.ofSeconds(30);
  private static final Duration ISSUE_WINDOW = Duration.ofHours(1);
  private static final int MAX_ISSUES_PER_WINDOW = 5;
  private static final Duration VERIFIED_TTL = Duration.ofMinutes(10);

  // 확인과 삭제를 나누면 같은 인증으로 동시에 온 가입이 모두 통과한다.
  private static final String CLAIM_SCRIPT =
      """
      if redis.call('GET', KEYS[1]) ~= ARGV[1] then
        return 0
      end
      local remaining = redis.call('PTTL', KEYS[1])
      redis.call('DEL', KEYS[1])
      return remaining
      """;

  private final RedissonClient redissonClient;
  private final FixedWindowRateLimiter rateLimiter;
  private final OneTimeCodeStore codeStore;
  // 문자를 보내지 않는 데모에서 인증번호를 화면에 보여주려고 켠다. 켜면 본인확인 효과가 없으므로 기본은 꺼짐이다.
  private final boolean demoExpose;

  public PhoneVerificationService(
      RedissonClient redissonClient,
      FixedWindowRateLimiter rateLimiter,
      @Value("${jbank.signup.phone-verification.demo-expose:false}") boolean demoExpose) {
    this.redissonClient = redissonClient;
    this.rateLimiter = rateLimiter;
    this.codeStore =
        new OneTimeCodeStore(
            redissonClient,
            "signup:otp",
            CODE_TTL,
            MAX_ATTEMPTS,
            // 인증 ID를 섞어, 같은 번호가 여러 인증에 나와도 저장된 값으로는 알 수 없게 한다.
            (id, code) -> HmacSha256.hash("otp:" + id + ":" + code, HmacKeyHolder.getKey()));
    this.demoExpose = demoExpose;
  }

  public PhoneVerificationResponse issue(String phone) {
    String phoneHash = phoneHash(phone);
    // 간격을 먼저 본다. 간격에 걸린 요청은 시간당 횟수를 쓰지 않는다.
    if (!rateLimiter.tryAcquire("signup:interval:" + phoneHash, 1, RESEND_INTERVAL)
        || !rateLimiter.tryAcquire(
            "signup:hourly:" + phoneHash, MAX_ISSUES_PER_WINDOW, ISSUE_WINDOW)) {
      throw new CustomerException(
          ErrorCode.COMMON_008_TOO_MANY_REQUESTS, "인증번호를 너무 자주 요청했습니다. 잠시 뒤 다시 시도해주세요");
    }

    String verificationId = UUID.randomUUID().toString();
    // 다시 받으면 이전 번호는 쓸 수 없다.
    String previousId = bucket("signup:latest:" + phoneHash).getAndDelete();
    if (previousId != null) {
      codeStore.discard(previousId);
    }
    OffsetDateTime expiresAt = OffsetDateTime.now().plus(CODE_TTL);
    String code = codeStore.issue(verificationId);
    pending(verificationId).set(phoneHash, CODE_TTL);
    bucket("signup:latest:" + phoneHash).set(verificationId, CODE_TTL);

    // 인증번호와 휴대폰번호는 어떤 로그 수준에서도 남기지 않는다.
    log.info("가입 인증번호 발급: verificationId={}", verificationId);
    return new PhoneVerificationResponse(verificationId, expiresAt, demoExpose ? code : null);
  }

  public void confirm(UUID verificationId, String otpCode) {
    String id = verificationId.toString();
    String phoneHash = pending(id).get();
    if (phoneHash == null) {
      throw verificationRequired();
    }
    switch (codeStore.verify(id, otpCode)) {
      case MATCH -> {
        bucket(verifiedKey(id)).set(phoneHash, VERIFIED_TTL);
        pending(id).delete();
      }
      case MISMATCH -> throw new CustomerException(ErrorCode.AUTH_004_OTP_MISMATCH);
      case LIMIT_EXCEEDED, ALREADY_USED, EXPIRED -> throw verificationRequired();
    }
  }

  /**
   * 가입에 쓸 인증을 선점한다. 한 인증은 한 요청만 선점할 수 있다. 번호가 다르면 선점하지 않고 거절한다.
   *
   * @throws CustomerException 인증이 없거나, 끝나지 않았거나, 만료됐거나, 이미 쓰였거나, 번호가 다르면 AUTH_006
   */
  public Claim claim(UUID verificationId, String phone) {
    if (verificationId == null) {
      throw verificationRequired();
    }
    String id = verificationId.toString();
    String phoneHash = phoneHash(phone);
    Long remainingMillis =
        redissonClient
            .getScript(StringCodec.INSTANCE)
            .eval(
                RScript.Mode.READ_WRITE,
                CLAIM_SCRIPT,
                RScript.ReturnType.INTEGER,
                List.of(verifiedKey(id)),
                phoneHash);
    if (remainingMillis <= 0) {
      throw verificationRequired();
    }
    return new Claim(id, phoneHash, Instant.now().plusMillis(remainingMillis));
  }

  /** 가입이 되돌려졌을 때 인증을 남은 유효시간만큼 다시 쓸 수 있게 한다. 실패해도 고객은 인증을 다시 받으면 된다. */
  public void restore(Claim claim) {
    Duration remaining = Duration.between(Instant.now(), claim.expiresAt());
    if (remaining.toMillis() <= 0) {
      return;
    }
    try {
      bucket(verifiedKey(claim.verificationId())).set(claim.phoneHash(), remaining);
    } catch (RedisException e) {
      log.warn("가입 인증을 되돌리지 못함: verificationId={}", claim.verificationId());
    }
  }

  /** 선점한 인증. 되돌릴 때 필요한 값만 담는다. */
  public record Claim(String verificationId, String phoneHash, Instant expiresAt) {

    @Override
    public String toString() {
      return "Claim[verificationId="
          + verificationId
          + ", phoneHash=***, expiresAt="
          + expiresAt
          + "]";
    }
  }

  private static CustomerException verificationRequired() {
    return new CustomerException(ErrorCode.AUTH_006_PHONE_VERIFICATION_REQUIRED);
  }

  private static String phoneHash(String phone) {
    return HmacSha256.hash("phone:" + PhoneNumber.normalize(phone), HmacKeyHolder.getKey());
  }

  private RBucket<String> pending(String verificationId) {
    return bucket("signup:pending:" + verificationId);
  }

  private static String verifiedKey(String verificationId) {
    return "signup:verified:" + verificationId;
  }

  private RBucket<String> bucket(String key) {
    return redissonClient.getBucket(key, StringCodec.INSTANCE);
  }
}
