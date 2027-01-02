package com.jbank.auth.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** API설계 2.2절 — 고객 인증 토큰 15분, 갱신 토큰 14일. 운영자 토큰은 30분이고 갱신이 없다(ADR 0016). */
@Component
public class JwtTokenProvider {

  private static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
  private static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(14);
  private static final Duration OPERATOR_TOKEN_TTL = Duration.ofMinutes(30);

  // 세 토큰의 서명 키가 같아, 이 표시로 용도를 구분한다(ADR 0016·0017).
  private static final String TOKEN_TYPE_CLAIM = "token_type";
  private static final String ACCESS_TOKEN_TYPE = "ACCESS";
  private static final String REFRESH_TOKEN_TYPE = "REFRESH";
  private static final String OPERATOR_TOKEN_TYPE = "OPERATOR";
  // 체험을 모르는 이전 버전이나 체험을 끈 서버가 거절하도록 운영자 토큰과 종류를 나눈다.
  private static final String DEMO_TOKEN_TYPE = "DEMO";

  // 로그아웃·비활성 뒤 이전 운영자 토큰을 거절하는 데 쓴다.
  private static final String TOKEN_VERSION_CLAIM = "token_version";

  private final SecretKey key;

  public JwtTokenProvider(@Value("${jbank.jwt.secret}") String secret) {
    this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
  }

  public Duration getAccessTokenTtl() {
    return ACCESS_TOKEN_TTL;
  }

  public Duration getRefreshTokenTtl() {
    return REFRESH_TOKEN_TTL;
  }

  public Duration getOperatorTokenTtl() {
    return OPERATOR_TOKEN_TTL;
  }

  public String createAccessToken(Long customerId) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(String.valueOf(customerId))
        .claim(TOKEN_TYPE_CLAIM, ACCESS_TOKEN_TYPE)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(ACCESS_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  public String createRefreshToken(Long customerId, String jti) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(String.valueOf(customerId))
        .claim(TOKEN_TYPE_CLAIM, REFRESH_TOKEN_TYPE)
        .id(jti)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(REFRESH_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  public String createOperatorToken(Long operatorId, long tokenVersion) {
    return createOperatorToken(operatorId, tokenVersion, OPERATOR_TOKEN_TYPE);
  }

  public String createDemoToken(Long operatorId, long tokenVersion) {
    return createOperatorToken(operatorId, tokenVersion, DEMO_TOKEN_TYPE);
  }

  private String createOperatorToken(Long operatorId, long tokenVersion, String tokenType) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(String.valueOf(operatorId))
        .claim(TOKEN_TYPE_CLAIM, tokenType)
        .claim(TOKEN_VERSION_CLAIM, tokenVersion)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(OPERATOR_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  /** 운영자 토큰만 읽는다. 고객 토큰이면 빈 값이다. 로그아웃·비활성 여부는 여기서 알 수 없어 호출자가 DB로 확인한다. */
  public Optional<OperatorToken> parseOperatorToken(String token) {
    return parseOperatorToken(token, OPERATOR_TOKEN_TYPE);
  }

  public Optional<OperatorToken> parseDemoToken(String token) {
    return parseOperatorToken(token, DEMO_TOKEN_TYPE);
  }

  private Optional<OperatorToken> parseOperatorToken(String token, String tokenType) {
    return parseSigned(token)
        .filter(claims -> tokenType.equals(claims.get(TOKEN_TYPE_CLAIM)))
        .map(
            claims ->
                new OperatorToken(
                    Long.valueOf(claims.getSubject()),
                    claims.get(TOKEN_VERSION_CLAIM, Long.class)));
  }

  public record OperatorToken(Long operatorId, long tokenVersion) {}

  /** 인증 토큰만 읽는다. 서명·만료 검증에 실패하거나 다른 종류면 빈 값이다. 이유를 구분해서 처리할 필요가 없다. */
  public Optional<Claims> parseAccessToken(String token) {
    return parseSigned(token)
        .filter(
            claims ->
                ACCESS_TOKEN_TYPE.equals(claims.get(TOKEN_TYPE_CLAIM))
                    || isLegacyAccessToken(claims));
  }

  /** 갱신 토큰만 읽는다. 다른 종류를 여기서 걸러야 재사용으로 오인해 그 고객의 세션을 폐기하지 않는다. */
  public Optional<Claims> parseRefreshToken(String token) {
    return parseSigned(token)
        .filter(
            claims ->
                REFRESH_TOKEN_TYPE.equals(claims.get(TOKEN_TYPE_CLAIM))
                    || isLegacyRefreshToken(claims));
  }

  // 종류 표시가 생기기 전에 발급된 토큰은 jti로 구분한다. 갱신 토큰에만 jti를 넣어 왔다. 배포했다고 로그인이 풀리지 않게
  // 하려는 임시 규칙이며, 표시 없는 토큰을 발급하는 버전이 내려간 지 14일이 지나면 아래 두 메서드를 지운다(ADR 0017).
  private static boolean isLegacyAccessToken(Claims claims) {
    return claims.get(TOKEN_TYPE_CLAIM) == null && claims.getId() == null;
  }

  private static boolean isLegacyRefreshToken(Claims claims) {
    return claims.get(TOKEN_TYPE_CLAIM) == null && claims.getId() != null;
  }

  private Optional<Claims> parseSigned(String token) {
    try {
      return Optional.of(
          Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload());
    } catch (JwtException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
