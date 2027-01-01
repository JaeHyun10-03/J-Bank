package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import com.jbank.auth.dto.OperatorLoginRequest;
import com.jbank.auth.dto.OperatorLoginResponse;
import com.jbank.auth.dto.OperatorProfileResponse;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * 운영자 로그인·로그아웃과 요청별 토큰 확인(ADR 0016). 고객 로그인과 달리 갱신 토큰이 없어 30분 뒤에는 다시 로그인한다.
 *
 * <p>bcrypt 비교가 수십 ms 걸리므로 그동안 DB 커넥션을 잡고 있지 않도록 login에는 @Transactional을 걸지 않는다.
 */
@Service
public class OperatorAuthService {

  /** bcrypt는 72바이트까지만 비교에 쓴다. 그보다 긴 비밀번호는 뒷부분이 달라도 같다고 판정될 수 있어 받지 않는다. */
  public static final int MAX_PASSWORD_BYTES = 72;

  private final OperatorRepository operatorRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtTokenProvider jwtTokenProvider;
  private final LoginAttemptService loginAttemptService;
  private final LoginAuditor loginAuditor;
  // 없는 로그인ID에도 같은 비용의 비교를 하려고 쓰는 값. 응답 시간으로 ID 존재를 알 수 없게 한다.
  private final String unknownOperatorHash;

  public OperatorAuthService(
      OperatorRepository operatorRepository,
      PasswordEncoder passwordEncoder,
      JwtTokenProvider jwtTokenProvider,
      LoginAttemptService loginAttemptService,
      LoginAuditor loginAuditor) {
    this.operatorRepository = operatorRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtTokenProvider = jwtTokenProvider;
    this.loginAttemptService = loginAttemptService;
    this.loginAuditor = loginAuditor;
    this.unknownOperatorHash = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  public OperatorAuthResult login(OperatorLoginRequest request) {
    String loginId = request.loginId();
    if (request.password().getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
      throw new AuthException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "비밀번호는 " + MAX_PASSWORD_BYTES + "바이트를 넘을 수 없습니다");
    }
    if (loginAttemptService.isLocked(LoginAttemptService.Subject.OPERATOR, loginId)) {
      throw new AuthException(ErrorCode.AUTH_002_ACCOUNT_LOCKED);
    }

    Optional<Operator> found = operatorRepository.findByLoginId(loginId);
    boolean passwordMatches =
        passwordEncoder.matches(
            request.password(), found.map(Operator::getPasswordHash).orElse(unknownOperatorHash));
    // 없는 ID·틀린 비밀번호·비활성 계정을 응답으로도 잠금 횟수로도 구분할 수 없게 똑같이 처리한다.
    if (found.isEmpty() || !passwordMatches || found.get().getStatus() != OperatorStatus.ACTIVE) {
      long failures =
          loginAttemptService.recordFailure(LoginAttemptService.Subject.OPERATOR, loginId);
      found.ifPresent(
          operator ->
              loginAuditor.failed(
                  LoginAttemptService.Subject.OPERATOR, operator.getOperatorId(), failures));
      throw new AuthException(ErrorCode.AUTH_001_INVALID_CREDENTIALS);
    }
    loginAttemptService.reset(LoginAttemptService.Subject.OPERATOR, loginId);

    Operator operator = found.get();
    String token =
        jwtTokenProvider.createOperatorToken(operator.getOperatorId(), operator.getTokenVersion());
    OffsetDateTime expiresAt =
        Instant.now()
            .plus(jwtTokenProvider.getOperatorTokenTtl())
            .atZone(ZoneId.systemDefault())
            .toOffsetDateTime();
    loginAuditor.succeeded(LoginAttemptService.Subject.OPERATOR, operator.getOperatorId());
    return new OperatorAuthResult(
        new OperatorLoginResponse(
            String.valueOf(operator.getOperatorId()),
            operator.getLoginId(),
            operator.getRole(),
            operator.isPasswordChangeRequired(),
            expiresAt,
            UUID.randomUUID().toString()),
        token);
  }

  /** 이 운영자에게 발급된 토큰을 모두 무효로 한다. 다른 기기의 로그인도 함께 끝난다. */
  public void logout(Long operatorId) {
    operatorRepository.revokeTokens(operatorId);
  }

  public OperatorProfileResponse getProfile(Long operatorId) {
    return operatorRepository
        .findById(operatorId)
        .map(OperatorProfileResponse::from)
        .orElseThrow(() -> new AuthException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  /** 서명·만료가 맞고, 운영자가 지금도 활성이며, 로그아웃 이후에 발급된 토큰일 때만 운영자를 돌려준다. */
  public Optional<OperatorPrincipal> authenticate(String operatorToken) {
    return jwtTokenProvider
        .parseOperatorToken(operatorToken)
        .flatMap(
            token ->
                operatorRepository.findByOperatorIdAndStatusAndTokenVersion(
                    token.operatorId(), OperatorStatus.ACTIVE, token.tokenVersion()))
        .map(
            operator ->
                new OperatorPrincipal(
                    operator.getOperatorId(),
                    operator.getRole(),
                    operator.isPasswordChangeRequired()));
  }

  /** 이번 요청의 운영자. 토큰이 아니라 DB에서 지금 읽은 값이다. */
  public record OperatorPrincipal(
      Long operatorId, OperatorRole role, boolean passwordChangeRequired) {}
}
