package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import com.jbank.auth.dto.OperatorLoginRequest;
import com.jbank.auth.dto.OperatorLoginResponse;
import com.jbank.auth.dto.OperatorPasswordChangeRequest;
import com.jbank.auth.dto.OperatorProfileResponse;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.ErrorCode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 운영자 로그인·로그아웃과 요청별 토큰 확인(ADR 0016). 고객 로그인과 달리 갱신 토큰이 없어 30분 뒤에는 다시 로그인한다.
 *
 * <p>bcrypt 비교가 수십 ms 걸리므로 그동안 DB 커넥션을 잡고 있지 않도록 login에는 @Transactional을 걸지 않는다.
 */
@Service
public class OperatorAuthService {

  private final OperatorRepository operatorRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtTokenProvider jwtTokenProvider;
  private final LoginAttemptService loginAttemptService;
  private final LoginAuditor loginAuditor;
  private final DemoOperatorService demoOperatorService;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;
  // 없는 로그인ID에도 같은 비용의 비교를 하려고 쓰는 값. 응답 시간으로 ID 존재를 알 수 없게 한다.
  private final String unknownOperatorHash;

  public OperatorAuthService(
      OperatorRepository operatorRepository,
      PasswordEncoder passwordEncoder,
      JwtTokenProvider jwtTokenProvider,
      LoginAttemptService loginAttemptService,
      LoginAuditor loginAuditor,
      DemoOperatorService demoOperatorService,
      ApplicationEventPublisher eventPublisher,
      TransactionTemplate transactionTemplate) {
    this.operatorRepository = operatorRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtTokenProvider = jwtTokenProvider;
    this.loginAttemptService = loginAttemptService;
    this.loginAuditor = loginAuditor;
    this.demoOperatorService = demoOperatorService;
    this.eventPublisher = eventPublisher;
    this.transactionTemplate = transactionTemplate;
    this.unknownOperatorHash = passwordEncoder.encode(UUID.randomUUID().toString());
  }

  public OperatorAuthResult login(OperatorLoginRequest request) {
    String loginId = request.loginId();
    requireComparable(request.password());
    if (loginAttemptService.isLocked(LoginAttemptService.Subject.OPERATOR, loginId)) {
      throw new AuthException(ErrorCode.AUTH_002_ACCOUNT_LOCKED);
    }

    // 체험 계정은 비밀번호로 들어올 수 없다. 없는 아이디와 똑같이 다뤄 응답·시간·기록으로 구분되지 않게 한다.
    Optional<Operator> found =
        operatorRepository
            .findByLoginId(loginId)
            .filter(operator -> operator.getRole() != OperatorRole.DEMO);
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

  /**
   * 이 운영자에게 발급된 토큰을 모두 무효로 한다. 다른 기기의 로그인도 함께 끝난다. 체험 계정은 여러 방문자가 함께 쓰므로 그대로 두고, 나가는 사람의 쿠키만 지운다.
   */
  public void logout(OperatorViewer viewer) {
    if (!viewer.demo()) {
      operatorRepository.revokeTokens(viewer.operatorId());
    }
  }

  /** 현재 비밀번호를 확인하고 바꾼다. 로그인한 사람이 현재 비밀번호를 추측하지 못하게 로그인 실패와 같은 횟수로 센다. 바꾸면 이 운영자의 토큰을 모두 폐기한다. */
  public void changePassword(Long operatorId, OperatorPasswordChangeRequest request) {
    requireComparable(request.currentPassword());
    Operator operator =
        operatorRepository
            .findById(operatorId)
            .orElseThrow(() -> new AuthException(ErrorCode.COMMON_004_NOT_FOUND));
    String loginId = operator.getLoginId();
    if (loginAttemptService.isLocked(LoginAttemptService.Subject.OPERATOR, loginId)) {
      throw new AuthException(ErrorCode.AUTH_002_ACCOUNT_LOCKED);
    }
    String currentHash = operator.getPasswordHash();
    if (!passwordEncoder.matches(request.currentPassword(), currentHash)) {
      loginAuditor.failed(
          LoginAttemptService.Subject.OPERATOR,
          operatorId,
          loginAttemptService.recordFailure(LoginAttemptService.Subject.OPERATOR, loginId));
      throw new AuthException(ErrorCode.AUTH_008_CURRENT_PASSWORD_MISMATCH);
    }
    OperatorPasswordPolicy.requireValid(request.newPassword());
    if (request.newPassword().equals(request.currentPassword())) {
      throw new AuthException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "지금 쓰는 비밀번호와 다른 비밀번호를 입력해주세요");
    }
    String newHash = passwordEncoder.encode(request.newPassword());

    transactionTemplate.executeWithoutResult(
        status -> {
          Operator locked = operatorRepository.findByIdForUpdate(operatorId).orElseThrow();
          // 확인하는 사이 관리자가 초기화했으면 그 결과를 덮어쓰지 않는다.
          if (!locked.getPasswordHash().equals(currentHash)) {
            throw new AuthException(ErrorCode.COMMON_005_CONFLICT, "그사이 비밀번호가 바뀌었습니다. 다시 로그인해주세요");
          }
          locked.changePassword(newHash, false);
          operatorRepository.revokeTokens(operatorId);
          eventPublisher.publishEvent(
              AuditEvent.byOperator(
                  operatorId,
                  "OPERATOR_CHANGED",
                  "OPERATOR",
                  operatorId,
                  Map.of("change", "PASSWORD_CHANGED")));
        });
    loginAttemptService.reset(LoginAttemptService.Subject.OPERATOR, loginId);
  }

  private static void requireComparable(String password) {
    if (OperatorPasswordPolicy.isTooLong(password)) {
      throw new AuthException(
          ErrorCode.COMMON_001_VALIDATION_FAILED,
          "비밀번호는 " + OperatorPasswordPolicy.MAX_BYTES + "바이트를 넘을 수 없습니다");
    }
  }

  public OperatorProfileResponse getProfile(OperatorViewer viewer) {
    return operatorRepository
        .findById(viewer.operatorId())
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
        .or(() -> demoOperatorService.authenticate(operatorToken))
        .map(
            operator ->
                new OperatorPrincipal(
                    operator.getOperatorId(),
                    operator.getRole(),
                    operator.isPasswordChangeRequired()));
  }

  /** 체험 계정의 요청을 하나 센다. 한도를 넘었으면 false. */
  public boolean tryAcquireDemoRequest() {
    return demoOperatorService.tryAcquireRequest();
  }

  /** 이번 요청의 운영자. 토큰이 아니라 DB에서 지금 읽은 값이다. */
  public record OperatorPrincipal(
      Long operatorId, OperatorRole role, boolean passwordChangeRequired) {}
}
