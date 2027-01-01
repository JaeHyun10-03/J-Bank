package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import com.jbank.auth.dto.OperatorLoginResponse;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.common.masking.PersonalDataMask;
import com.jbank.common.ratelimit.FixedWindowRateLimiter;
import com.jbank.global.exception.ErrorCode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 비밀번호 없이 들어오는 체험 계정. 설정을 켠 환경에서만 동작하며 기본은 꺼짐이다.
 *
 * <p>방문자 모두가 계정 하나를 함께 쓴다. 토큰 종류를 운영자와 나눠, 설정을 끄거나 체험을 모르는 이전 버전으로 되돌리면 이미 준 토큰도 바로 거절된다.
 */
@Service
public class DemoOperatorService {

  /** bcrypt 형식이 아니라 어떤 비밀번호와도 맞지 않는다. */
  private static final String UNUSABLE_PASSWORD_HASH = "!";

  private static final Duration WINDOW = Duration.ofMinutes(1);
  private static final int MAX_LOGINS = 60;
  private static final int MAX_REQUESTS = 300;

  private final OperatorRepository operatorRepository;
  private final JwtTokenProvider jwtTokenProvider;
  private final FixedWindowRateLimiter rateLimiter;
  private final TransactionTemplate transactionTemplate;
  private final boolean enabled;

  public DemoOperatorService(
      OperatorRepository operatorRepository,
      JwtTokenProvider jwtTokenProvider,
      FixedWindowRateLimiter rateLimiter,
      TransactionTemplate transactionTemplate,
      @Value("${jbank.operator.demo-login:false}") boolean enabled) {
    this.operatorRepository = operatorRepository;
    this.jwtTokenProvider = jwtTokenProvider;
    this.rateLimiter = rateLimiter;
    this.transactionTemplate = transactionTemplate;
    this.enabled = enabled;
  }

  /** 꺼져 있으면 기능이 있다는 사실도 알리지 않는다(404). 누구나 부를 수 있어 로그인 기록은 남기지 않는다. */
  public OperatorAuthResult login() {
    if (!enabled) {
      throw new AuthException(ErrorCode.COMMON_004_NOT_FOUND);
    }
    if (!rateLimiter.tryAcquire("demo-operator-login", MAX_LOGINS, WINDOW)) {
      throw new AuthException(ErrorCode.COMMON_010_TOO_MANY_REQUESTS);
    }
    Operator demo = operatorRepository.findByRole(OperatorRole.DEMO).orElseGet(this::create);
    if (demo.getStatus() != OperatorStatus.ACTIVE) {
      throw new AuthException(ErrorCode.COMMON_004_NOT_FOUND);
    }
    return new OperatorAuthResult(
        new OperatorLoginResponse(
            String.valueOf(demo.getOperatorId()),
            PersonalDataMask.loginId(demo.getLoginId()),
            OperatorRole.DEMO,
            false,
            OffsetDateTime.now().plus(jwtTokenProvider.getOperatorTokenTtl()),
            UUID.randomUUID().toString()),
        jwtTokenProvider.createDemoToken(demo.getOperatorId(), demo.getTokenVersion()));
  }

  // 처음 쓸 때 만든다. 동시에 들어온 방문자들이 둘을 만들지 않게 잠근 뒤 다시 확인한다. 이미 있는 운영자와 겹치지 않도록
  // 로그인ID에 임의 값을 붙인다.
  private Operator create() {
    return transactionTemplate.execute(
        status -> {
          operatorRepository.lockForManagement();
          return operatorRepository
              .findByRole(OperatorRole.DEMO)
              .orElseGet(
                  () ->
                      operatorRepository.save(
                          new Operator(
                              "demo-" + UUID.randomUUID(),
                              UNUSABLE_PASSWORD_HASH,
                              OperatorRole.DEMO,
                              false)));
        });
  }

  Optional<Operator> authenticate(String token) {
    if (!enabled) {
      return Optional.empty();
    }
    return jwtTokenProvider
        .parseDemoToken(token)
        .flatMap(
            demo ->
                operatorRepository.findByOperatorIdAndStatusAndTokenVersion(
                    demo.operatorId(), OperatorStatus.ACTIVE, demo.tokenVersion()))
        .filter(operator -> operator.getRole() == OperatorRole.DEMO);
  }

  /** 모든 방문자의 요청을 합쳐 센다. */
  boolean tryAcquireRequest() {
    return rateLimiter.tryAcquire("demo-operator-request", MAX_REQUESTS, WINDOW);
  }
}
