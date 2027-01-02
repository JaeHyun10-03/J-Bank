package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.auth.dto.LoginRequest;
import com.jbank.auth.jwt.RefreshTokenStore;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.dto.CustomerRegisterRequest;
import com.jbank.testsupport.PhoneVerifications;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 토큰을 용도가 다른 쿠키에 넣으면 거절되는지 실제 필터체인·PostgreSQL·Redis로 확인한다(ADR 0017). "표시 없는" 토큰은 token_type이 생기기 전에
 * 발급된 토큰이다.
 */
@SpringBootTest
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false",
      PhoneVerifications.DEMO_EXPOSE
    })
@AutoConfigureMockMvc
class TokenTypeIntegrationTest {

  private static final String JWT_SECRET = "test-secret-key-at-least-32-bytes-long-for-hs256";
  private static final SecretKey JWT_KEY =
      Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8));
  private static final Duration VALID = Duration.ofMinutes(1);
  private static final Duration EXPIRED = Duration.ofMinutes(-1);
  private static final AtomicInteger SEQUENCE = new AtomicInteger();

  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  static {
    POSTGRES.start();
    REDIS.start();
  }

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.jwt.secret", () -> JWT_SECRET);
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private RefreshTokenStore refreshTokenStore;

  private Session session;

  // 시험마다 새 고객으로 로그인해 다른 시험의 Redis 상태에 기대지 않는다.
  @BeforeEach
  void setUp() throws Exception {
    session = registerAndLogin();
  }

  @ParameterizedTest(name = "표시 없는 기존 토큰={0}")
  @ValueSource(booleans = {false, true})
  void 갱신_토큰을_인증_쿠키에_넣으면_401이다(boolean legacy) throws Exception {
    String refreshToken =
        legacy
            ? token(null, refreshTokenStore.issue(session.customerId()), VALID)
            : session.refresh();

    expectUnauthenticated(callProtectedApi(refreshToken));
    // 대조군: 같은 고객의 인증 토큰은 통과한다.
    callProtectedApi(session.access()).andExpect(status().isOk());
  }

  @ParameterizedTest(name = "표시 없는 기존 토큰={0}")
  @ValueSource(booleans = {false, true})
  void 인증_토큰으로_재발급하면_401이고_기존_세션은_유지된다(boolean legacy) throws Exception {
    String accessToken = legacy ? token(null, null, VALID) : session.access();

    expectRefreshRejected(refresh(accessToken));

    refresh(session.refresh()).andExpect(status().isOk());
  }

  @Test
  void 로그인부터_재발급과_로그아웃까지_그대로_동작한다() throws Exception {
    callProtectedApi(session.access()).andExpect(status().isOk());

    MockHttpServletResponse refreshed =
        refresh(session.refresh()).andExpect(status().isOk()).andReturn().getResponse();
    assertCookie(refreshed.getCookie("access_token"), 900);
    assertCookie(refreshed.getCookie("refresh_token"), 1_209_600);
    String newAccess = refreshed.getCookie("access_token").getValue();
    String newRefresh = refreshed.getCookie("refresh_token").getValue();
    callProtectedApi(newAccess).andExpect(status().isOk());

    MockHttpServletResponse loggedOut =
        mockMvc
            .perform(
                post("/api/v1/auth/logout")
                    .cookie(new Cookie("access_token", newAccess), csrfCookie())
                    .header("X-CSRF-TOKEN", session.csrf()))
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse();
    assertCookie(loggedOut.getCookie("access_token"), 0);
    assertCookie(loggedOut.getCookie("refresh_token"), 0);
    expectRefreshRejected(refresh(newRefresh));
  }

  @Test
  void 이미_쓴_갱신_토큰을_다시_쓰면_계열_전체가_폐기된다() throws Exception {
    MockHttpServletResponse refreshed =
        refresh(session.refresh()).andExpect(status().isOk()).andReturn().getResponse();

    expectRefreshRejected(refresh(session.refresh()));
    expectRefreshRejected(refresh(refreshed.getCookie("refresh_token").getValue()));
  }

  @Test
  void 표시_없는_기존_인증_토큰은_만료될_때까지_쓸_수_있다() throws Exception {
    callProtectedApi(token(null, null, VALID)).andExpect(status().isOk());
    expectUnauthenticated(callProtectedApi(token(null, null, EXPIRED)));
  }

  @Test
  void 표시_없는_기존_갱신_토큰으로_재발급하면_표시_있는_토큰을_받는다() throws Exception {
    String jti = refreshTokenStore.issue(session.customerId());
    expectRefreshRejected(refresh(token(null, jti, EXPIRED)));

    MockHttpServletResponse refreshed =
        refresh(token(null, jti, VALID)).andExpect(status().isOk()).andReturn().getResponse();

    assertThat(claims(refreshed.getCookie("access_token").getValue()).get("token_type"))
        .isEqualTo("ACCESS");
    assertThat(claims(refreshed.getCookie("refresh_token").getValue()).get("token_type"))
        .isEqualTo("REFRESH");
  }

  @ParameterizedTest(name = "token_type={0}, jti 있음={1}")
  @CsvSource({"OPERATOR,false", "OPERATOR,true", "UNKNOWN,false", "UNKNOWN,true"})
  void 고객용이_아닌_종류는_인증_쿠키에서_401이다(String type, boolean withJti) throws Exception {
    expectUnauthenticated(callProtectedApi(token(type, unknownJti(withJti), VALID)));
  }

  @ParameterizedTest(name = "token_type={0}, jti 있음={1}")
  @CsvSource({"OPERATOR,false", "OPERATOR,true", "UNKNOWN,false", "UNKNOWN,true"})
  void 고객용이_아닌_종류로_재발급하면_401이고_기존_세션은_유지된다(String type, boolean withJti) throws Exception {
    expectRefreshRejected(refresh(token(type, unknownJti(withJti), VALID)));

    refresh(session.refresh()).andExpect(status().isOk());
  }

  private ResultActions callProtectedApi(String accessToken) throws Exception {
    return mockMvc.perform(
        get("/api/v1/customers/" + session.customerId() + "/accounts")
            .cookie(new Cookie("access_token", accessToken)));
  }

  private ResultActions refresh(String refreshToken) throws Exception {
    return mockMvc.perform(
        post("/api/v1/auth/refresh")
            .cookie(new Cookie("refresh_token", refreshToken), csrfCookie())
            .header("X-CSRF-TOKEN", session.csrf()));
  }

  private Cookie csrfCookie() {
    return new Cookie("XSRF-TOKEN", session.csrf());
  }

  private static void expectUnauthenticated(ResultActions result) throws Exception {
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("COMMON_002_UNAUTHORIZED"));
  }

  private static void expectRefreshRejected(ResultActions result) throws Exception {
    result
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error.code").value("AUTH_003_REFRESH_TOKEN_INVALID"))
        .andExpect(header().doesNotExist("Set-Cookie"));
  }

  private static void assertCookie(Cookie cookie, int maxAge) {
    assertThat(cookie.isHttpOnly()).isTrue();
    assertThat(cookie.getSecure()).isTrue();
    assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.getMaxAge()).isEqualTo(maxAge);
  }

  /** 서버와 같은 키로 직접 서명한다. type이 null이면 표시가 생기기 전의 토큰과 같은 모양이다. */
  private String token(String type, String jti, Duration ttl) {
    JwtBuilder builder =
        Jwts.builder()
            .subject(String.valueOf(session.customerId()))
            .expiration(Date.from(Instant.now().plus(ttl)));
    if (type != null) {
      builder.claim("token_type", type);
    }
    if (jti != null) {
      builder.id(jti);
    }
    return builder.signWith(JWT_KEY).compact();
  }

  private static String unknownJti(boolean present) {
    return present ? UUID.randomUUID().toString() : null;
  }

  private static Claims claims(String token) {
    return Jwts.parser().verifyWith(JWT_KEY).build().parseSignedClaims(token).getPayload();
  }

  private Session registerAndLogin() throws Exception {
    int number = SEQUENCE.incrementAndGet();
    String loginId = "tokentype" + number;
    String phone = "010-1234-%04d".formatted(number);
    mockMvc
        .perform(
            post("/api/v1/customers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new CustomerRegisterRequest(
                            "정민성",
                            loginId,
                            "Passw0rd!23",
                            "900101" + (1_000_000 + number),
                            LocalDate.of(1990, 1, 1),
                            phone,
                            "서울특별시 강남구",
                            "회사원",
                            IdentityVerificationMethod.FACE_TO_FACE,
                            "생활비 관리",
                            "근로소득",
                            PhoneVerifications.verified(mockMvc, objectMapper, phone)))))
        .andExpect(status().isCreated());
    MockHttpServletResponse response =
        mockMvc
            .perform(
                post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(new LoginRequest(loginId, "Passw0rd!23"))))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse();
    assertCookie(response.getCookie("access_token"), 900);
    assertCookie(response.getCookie("refresh_token"), 1_209_600);
    String access = response.getCookie("access_token").getValue();
    return new Session(
        Long.valueOf(claims(access).getSubject()),
        access,
        response.getCookie("refresh_token").getValue(),
        response.getCookie("XSRF-TOKEN").getValue());
  }

  private record Session(Long customerId, String access, String refresh, String csrf) {}
}
