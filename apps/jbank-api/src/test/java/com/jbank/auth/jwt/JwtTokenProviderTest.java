package com.jbank.auth.jwt;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JwtTokenProviderTest {

  private final JwtTokenProvider provider =
      new JwtTokenProvider("test-secret-key-at-least-32-bytes-long-for-hs256");

  @Test
  void 발급한_인증토큰을_파싱하면_고객ID가_그대로_나온다() {
    String token = provider.createAccessToken(42L);

    Optional<Claims> claims = provider.parseAccessToken(token);

    assertThat(claims).isPresent();
    assertThat(claims.get().getSubject()).isEqualTo("42");
  }

  @Test
  void 발급한_갱신토큰을_파싱하면_jti가_그대로_나온다() {
    String token = provider.createRefreshToken(42L, "jti-1234");

    Optional<Claims> claims = provider.parseRefreshToken(token);

    assertThat(claims).isPresent();
    assertThat(claims.get().getSubject()).isEqualTo("42");
    assertThat(claims.get().getId()).isEqualTo("jti-1234");
  }

  @Test
  void 위조된_토큰은_파싱에_실패한다() {
    String token = provider.createAccessToken(42L);
    String tampered = token.substring(0, token.length() - 1) + (token.endsWith("a") ? "b" : "a");

    Optional<Claims> claims = provider.parseAccessToken(tampered);

    assertThat(claims).isEmpty();
  }

  @Test
  void 다른_키로_서명된_토큰은_파싱에_실패한다() {
    JwtTokenProvider other = new JwtTokenProvider("different-secret-key-at-least-32-bytes-long");
    String token = other.createAccessToken(42L);

    Optional<Claims> claims = provider.parseAccessToken(token);

    assertThat(claims).isEmpty();
  }

  @Test
  void 운영자_토큰은_고객_토큰으로_읽히지_않는다() {
    String operatorToken = provider.createOperatorToken(42L, 3);

    assertThat(provider.parseAccessToken(operatorToken)).isEmpty();
    assertThat(provider.parseRefreshToken(operatorToken)).isEmpty();
    assertThat(provider.parseOperatorToken(operatorToken))
        .contains(new JwtTokenProvider.OperatorToken(42L, 3));
  }

  @Test
  void 고객_토큰은_운영자_토큰으로_읽히지_않는다() {
    assertThat(provider.parseOperatorToken(provider.createAccessToken(42L))).isEmpty();
    assertThat(provider.parseOperatorToken(provider.createRefreshToken(42L, "jti"))).isEmpty();
  }

  @Test
  void 만료되거나_다른_키로_서명된_운영자_토큰은_거절한다() {
    JwtTokenProvider other = new JwtTokenProvider("different-secret-key-at-least-32-bytes-long");
    String expired =
        io.jsonwebtoken.Jwts.builder()
            .subject("42")
            .claim("token_type", "OPERATOR")
            .claim("token_version", 0)
            .expiration(java.util.Date.from(java.time.Instant.now().minusSeconds(1)))
            .signWith(
                io.jsonwebtoken.security.Keys.hmacShaKeyFor(
                    "test-secret-key-at-least-32-bytes-long-for-hs256"
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8)))
            .compact();

    assertThat(provider.parseOperatorToken(expired)).isEmpty();
    assertThat(provider.parseOperatorToken(other.createOperatorToken(42L, 0))).isEmpty();
  }

  @Test
  void 인증토큰과_갱신토큰은_서로의_자리에서_읽히지_않는다() {
    assertThat(provider.parseRefreshToken(provider.createAccessToken(42L))).isEmpty();
    assertThat(provider.parseAccessToken(provider.createRefreshToken(42L, "jti-1234"))).isEmpty();
  }

  @Test
  void 종류_표시가_없는_기존_토큰은_jti_유무로_구분한다() {
    String legacyAccess = token(null, null, 60);
    String legacyRefresh = token(null, "jti-1234", 60);

    assertThat(provider.parseAccessToken(legacyAccess)).isPresent();
    assertThat(provider.parseRefreshToken(legacyAccess)).isEmpty();
    assertThat(provider.parseRefreshToken(legacyRefresh)).isPresent();
    assertThat(provider.parseAccessToken(legacyRefresh)).isEmpty();
  }

  // 문자열이 아닌 값도 모르는 종류로 보고 거절해야 한다. 예외가 나면 401이 아니라 500이 된다.
  @Test
  void 고객용이_아닌_종류는_jti와_관계없이_거절한다() {
    for (Object type : List.of("OPERATOR", "UNKNOWN", "access", "", 1)) {
      for (String jti : new String[] {null, "jti-1234"}) {
        assertThat(provider.parseAccessToken(token(type, jti, 60))).isEmpty();
        assertThat(provider.parseRefreshToken(token(type, jti, 60))).isEmpty();
      }
    }
  }

  @Test
  void 만료된_토큰은_종류가_맞아도_거절한다() {
    assertThat(provider.parseAccessToken(token("ACCESS", null, -1))).isEmpty();
    assertThat(provider.parseRefreshToken(token("REFRESH", "jti-1234", -1))).isEmpty();
  }

  private static String token(Object type, String jti, long ttlSeconds) {
    JwtBuilder builder =
        Jwts.builder().subject("42").expiration(Date.from(Instant.now().plusSeconds(ttlSeconds)));
    if (type != null) {
      builder.claim("token_type", type);
    }
    if (jti != null) {
      builder.id(jti);
    }
    return builder
        .signWith(
            Keys.hmacShaKeyFor(
                "test-secret-key-at-least-32-bytes-long-for-hs256"
                    .getBytes(StandardCharsets.UTF_8)))
        .compact();
  }
}
