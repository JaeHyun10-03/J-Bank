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

  // 운영자 토큰에만 붙인다. 고객 토큰에는 표시가 없어, 이 표시가 생기기 전에 발급된 고객 토큰도 그대로 유효하다.
  private static final String TOKEN_TYPE_CLAIM = "token_type";
  private static final String OPERATOR_TOKEN_TYPE = "OPERATOR";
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
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(ACCESS_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  public String createRefreshToken(Long customerId, String jti) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(String.valueOf(customerId))
        .id(jti)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(REFRESH_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  public String createOperatorToken(Long operatorId, long tokenVersion) {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(String.valueOf(operatorId))
        .claim(TOKEN_TYPE_CLAIM, OPERATOR_TOKEN_TYPE)
        .claim(TOKEN_VERSION_CLAIM, tokenVersion)
        .issuedAt(Date.from(now))
        .expiration(Date.from(now.plus(OPERATOR_TOKEN_TTL)))
        .signWith(key)
        .compact();
  }

  /**
   * 고객 토큰(인증·갱신)을 읽는다. 서명·만료 검증에 실패하면 빈 값을 반환한다. 위조/만료를 구분해서 처리할 필요가 없다. 종류 표시가 있는 토큰은 고객 토큰이 아니므로
   * 거절한다 — subject를 고객ID로 읽으면 번호가 같은 고객이 된다.
   */
  public Optional<Claims> parse(String token) {
    return parseSigned(token).filter(claims -> claims.get(TOKEN_TYPE_CLAIM) == null);
  }

  /** 운영자 토큰만 읽는다. 고객 토큰이면 빈 값이다. 로그아웃·비활성 여부는 여기서 알 수 없어 호출자가 DB로 확인한다. */
  public Optional<OperatorToken> parseOperatorToken(String token) {
    return parseSigned(token)
        .filter(claims -> OPERATOR_TOKEN_TYPE.equals(claims.get(TOKEN_TYPE_CLAIM)))
        .map(
            claims ->
                new OperatorToken(
                    Long.valueOf(claims.getSubject()),
                    claims.get(TOKEN_VERSION_CLAIM, Long.class)));
  }

  public record OperatorToken(Long operatorId, long tokenVersion) {}

  private Optional<Claims> parseSigned(String token) {
    try {
      return Optional.of(
          Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload());
    } catch (JwtException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
