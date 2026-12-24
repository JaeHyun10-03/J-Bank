package com.jbank.auth.jwt;

import static org.assertj.core.api.Assertions.assertThat;

import io.jsonwebtoken.Claims;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JwtTokenProviderTest {

  private final JwtTokenProvider provider =
      new JwtTokenProvider("test-secret-key-at-least-32-bytes-long-for-hs256");

  @Test
  void 발급한_인증토큰을_파싱하면_고객ID가_그대로_나온다() {
    String token = provider.createAccessToken(42L);

    Optional<Claims> claims = provider.parse(token);

    assertThat(claims).isPresent();
    assertThat(claims.get().getSubject()).isEqualTo("42");
  }

  @Test
  void 발급한_갱신토큰을_파싱하면_jti가_그대로_나온다() {
    String token = provider.createRefreshToken(42L, "jti-1234");

    Optional<Claims> claims = provider.parse(token);

    assertThat(claims).isPresent();
    assertThat(claims.get().getSubject()).isEqualTo("42");
    assertThat(claims.get().getId()).isEqualTo("jti-1234");
  }

  @Test
  void 위조된_토큰은_파싱에_실패한다() {
    String token = provider.createAccessToken(42L);
    String tampered = token.substring(0, token.length() - 1) + (token.endsWith("a") ? "b" : "a");

    Optional<Claims> claims = provider.parse(tampered);

    assertThat(claims).isEmpty();
  }

  @Test
  void 다른_키로_서명된_토큰은_파싱에_실패한다() {
    JwtTokenProvider other = new JwtTokenProvider("different-secret-key-at-least-32-bytes-long");
    String token = other.createAccessToken(42L);

    Optional<Claims> claims = provider.parse(token);

    assertThat(claims).isEmpty();
  }

  @Test
  void 운영자_토큰은_고객_토큰으로_읽히지_않는다() {
    String operatorToken = provider.createOperatorToken(42L, 3);

    assertThat(provider.parse(operatorToken)).isEmpty();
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
}
