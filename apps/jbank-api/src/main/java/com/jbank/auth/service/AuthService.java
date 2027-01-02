package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.auth.dto.LoginRequest;
import com.jbank.auth.dto.LoginResponse;
import com.jbank.auth.dto.RefreshResponse;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.auth.jwt.RefreshTokenStore;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.global.exception.ErrorCode;
import io.jsonwebtoken.Claims;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

  private final CustomerRepository customerRepository;
  private final PasswordEncoder passwordEncoder;
  private final JwtTokenProvider jwtTokenProvider;
  private final RefreshTokenStore refreshTokenStore;
  private final LoginAttemptService loginAttemptService;
  private final LoginAuditor loginAuditor;

  public AuthService(
      CustomerRepository customerRepository,
      PasswordEncoder passwordEncoder,
      JwtTokenProvider jwtTokenProvider,
      RefreshTokenStore refreshTokenStore,
      LoginAttemptService loginAttemptService,
      LoginAuditor loginAuditor) {
    this.customerRepository = customerRepository;
    this.passwordEncoder = passwordEncoder;
    this.jwtTokenProvider = jwtTokenProvider;
    this.refreshTokenStore = refreshTokenStore;
    this.loginAttemptService = loginAttemptService;
    this.loginAuditor = loginAuditor;
  }

  // 트랜잭션을 걸지 않는다. bcrypt 비교가 끝날 때까지 커넥션을 쥐고 있지 않고, 감사 기록이 커넥션을 새로 얻을 때
  // 로그인이 쥔 커넥션과 서로 기다리지 않게 한다.
  public AuthResult<LoginResponse> login(LoginRequest request) {
    if (loginAttemptService.isLocked(request.loginId())) {
      throw new AuthException(ErrorCode.AUTH_002_ACCOUNT_LOCKED);
    }

    Customer customer =
        customerRepository
            .findByLoginId(request.loginId())
            .orElseThrow(() -> new AuthException(ErrorCode.AUTH_001_INVALID_CREDENTIALS));
    if (!passwordEncoder.matches(request.password(), customer.getPasswordHash())) {
      long failures = loginAttemptService.recordFailure(request.loginId());
      loginAuditor.failed(LoginAttemptService.Subject.CUSTOMER, customer.getCustomerId(), failures);
      throw new AuthException(ErrorCode.AUTH_001_INVALID_CREDENTIALS);
    }
    loginAttemptService.reset(request.loginId());

    Long customerId = customer.getCustomerId();
    Tokens tokens = issueTokens(customerId);
    loginAuditor.succeeded(LoginAttemptService.Subject.CUSTOMER, customerId);
    LoginResponse body =
        new LoginResponse(
            String.valueOf(customerId),
            customer.getName(),
            tokens.accessTokenExpiresAt,
            tokens.csrfToken);
    return new AuthResult<>(body, tokens.accessToken, tokens.refreshToken, tokens.csrfToken);
  }

  @Transactional(readOnly = true)
  public AuthResult<RefreshResponse> refresh(String refreshTokenCookieValue) {
    Claims claims =
        jwtTokenProvider
            .parseRefreshToken(refreshTokenCookieValue)
            .orElseThrow(() -> new AuthException(ErrorCode.AUTH_003_REFRESH_TOKEN_INVALID));
    Long customerId = Long.valueOf(claims.getSubject());
    String jti = claims.getId();

    String newJti = refreshTokenStore.rotate(customerId, jti);
    String accessToken = jwtTokenProvider.createAccessToken(customerId);
    String refreshToken = jwtTokenProvider.createRefreshToken(customerId, newJti);
    String csrfToken = UUID.randomUUID().toString();
    OffsetDateTime accessTokenExpiresAt =
        expiresAt(jwtTokenProvider.getAccessTokenTtl().toSeconds());

    RefreshResponse body = new RefreshResponse(accessTokenExpiresAt, csrfToken);
    return new AuthResult<>(body, accessToken, refreshToken, csrfToken);
  }

  public void logout(Long customerId) {
    refreshTokenStore.revokeAll(customerId);
  }

  private Tokens issueTokens(Long customerId) {
    String jti = refreshTokenStore.issue(customerId);
    String accessToken = jwtTokenProvider.createAccessToken(customerId);
    String refreshToken = jwtTokenProvider.createRefreshToken(customerId, jti);
    String csrfToken = UUID.randomUUID().toString();
    OffsetDateTime accessTokenExpiresAt =
        expiresAt(jwtTokenProvider.getAccessTokenTtl().toSeconds());
    return new Tokens(accessToken, refreshToken, csrfToken, accessTokenExpiresAt);
  }

  private static OffsetDateTime expiresAt(long ttlSeconds) {
    return Instant.now().plusSeconds(ttlSeconds).atZone(ZoneId.systemDefault()).toOffsetDateTime();
  }

  private record Tokens(
      String accessToken,
      String refreshToken,
      String csrfToken,
      OffsetDateTime accessTokenExpiresAt) {

    // 토큰 원문이라 로그나 예외 메시지에 섞여도 드러나지 않게 가린다.
    @Override
    public String toString() {
      return "Tokens[accessToken=***, refreshToken=***, csrfToken=***, accessTokenExpiresAt="
          + accessTokenExpiresAt
          + "]";
    }
  }
}
