package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.testsupport.PhoneVerifications;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

/** 가입 휴대폰 인증의 제한·만료·동시 가입을 실제 PostgreSQL·Redis로 확인한다. 시드 실행도 보려고 빈 DB를 따로 쓴다. */
@ActiveProfiles("seed")
@TestPropertySource(properties = PhoneVerifications.DEMO_EXPOSE)
class PhoneVerificationIntegrationTest extends AbstractRoleIntegrationTest {

  private static final String ISSUE = "/api/v1/customers/phone-verifications";
  private static final AtomicInteger SEQUENCE = new AtomicInteger();

  @DynamicPropertySource
  static void useOwnDatabase(DynamicPropertyRegistry registry) throws Exception {
    POSTGRES.execInContainer("createdb", "-U", POSTGRES.getUsername(), "signup");
    // 같은 이름은 부모가 등록한 값이 이긴다. 연결 풀 속성으로 넣어 덮어쓴다.
    registry.add(
        "spring.datasource.hikari.jdbc-url",
        () ->
            "jdbc:postgresql://%s:%d/signup"
                .formatted(POSTGRES.getHost(), POSTGRES.getMappedPort(5432)));
  }

  @Autowired private RedissonClient redissonClient;

  private record Issued(String id, String otpCode) {}

  @Test
  void 시드_데이터는_휴대폰_인증_없이_만들어진다() {
    assertThat(jdbcTemplate.queryForObject("select current_database()", String.class))
        .isEqualTo("signup");
    assertThat(customerRepository.findByLoginId("kim01")).isPresent();
    assertThat(customerRepository.findByLoginId("lee01")).isPresent();
  }

  @Test
  void 발급한_번호를_확인하면_가입할_수_있다() throws Exception {
    String phone = nextPhone();
    Issued issued = issue(phone);

    assertThat(confirm(issued.id(), issued.otpCode()).getStatus()).isEqualTo(200);
    // 표기만 다르고 같은 번호면 통과한다.
    String formatted = phone.replaceFirst("(\\d{3})(\\d{4})(\\d{4})", "$1-$2-$3");
    assertThat(register(signup(issued.id(), formatted)).getStatus()).isEqualTo(201);
  }

  @ParameterizedTest
  @ValueSource(strings = {"0212345678", "010123456", "010123456789", "phone", "+82 10-1234-5678"})
  void 휴대폰번호가_아니면_400이다(String phone) throws Exception {
    assertError(send(ISSUE, Map.of("phone", phone)), 400, "COMMON_001_VALIDATION_FAILED");
  }

  @ParameterizedTest
  @ValueSource(strings = {"12345", "1234567", "12345a", ""})
  void 인증번호가_숫자_6자리가_아니면_400이고_횟수를_쓰지_않는다(String otpCode) throws Exception {
    Issued issued = issue(nextPhone());
    for (int i = 0; i < 6; i++) {
      assertError(confirm(issued.id(), otpCode), 400, "COMMON_001_VALIDATION_FAILED");
    }
    assertThat(confirm(issued.id(), issued.otpCode()).getStatus()).isEqualTo(200);
  }

  @Test
  void 네_번_틀린_뒤에도_정답이면_통과한다() throws Exception {
    Issued issued = issue(nextPhone());
    for (int i = 0; i < 4; i++) {
      assertError(confirm(issued.id(), wrong(issued)), 400, "AUTH_004_OTP_MISMATCH");
    }
    assertThat(confirm(issued.id(), issued.otpCode()).getStatus()).isEqualTo(200);
  }

  @Test
  void 다섯_번_틀리면_정답도_거절한다() throws Exception {
    Issued issued = issue(nextPhone());
    for (int i = 0; i < 4; i++) {
      confirm(issued.id(), wrong(issued));
    }
    assertVerificationRequired(confirm(issued.id(), wrong(issued)));
    assertVerificationRequired(confirm(issued.id(), issued.otpCode()));
  }

  @Test
  void 동시에_20번_틀려도_비교는_5회를_넘지_않는다() throws Exception {
    Issued issued = issue(nextPhone());

    List<String> codes = race(20, i -> () -> errorCode(confirm(issued.id(), wrong(issued))));

    // 비교해서 틀렸다고 답한 것은 4건, 5번째는 폐기, 나머지는 비교 없이 거절이다.
    assertThat(codes).filteredOn("AUTH_004_OTP_MISMATCH"::equals).hasSize(4);
    assertThat(codes).filteredOn("AUTH_006_PHONE_VERIFICATION_REQUIRED"::equals).hasSize(16);
    assertVerificationRequired(confirm(issued.id(), issued.otpCode()));
  }

  @Test
  void 번호는_3분_동안_유효하고_지나면_다시_받아야_한다() throws Exception {
    Issued issued = issue(nextPhone());
    String key = "signup:otp:" + issued.id();
    assertThat(redissonClient.getBucket(key, StringCodec.INSTANCE).remainTimeToLive())
        .isBetween(170_000L, 180_000L);

    expire(key);

    assertVerificationRequired(confirm(issued.id(), issued.otpCode()));
    assertVerificationRequired(confirm(UUID.randomUUID().toString(), issued.otpCode()));
  }

  @Test
  void 다시_받으면_이전_번호는_쓸_수_없다() throws Exception {
    String phone = nextPhone();
    Issued first = issue(phone);
    skipResendInterval();
    Issued second = issue(phone);

    assertVerificationRequired(confirm(first.id(), first.otpCode()));
    assertThat(confirm(second.id(), second.otpCode()).getStatus()).isEqualTo(200);
  }

  @Test
  void 삼십초_안에_다시_요청하면_표기를_바꿔도_429다() throws Exception {
    String phone = nextPhone();
    issue(phone);
    String dashed = phone.replaceFirst("(\\d{3})(\\d{4})(\\d{4})", "$1-$2-$3");
    String spaced = phone.replaceFirst("(\\d{3})(\\d{4})(\\d{4})", " $1 $2 $3 ");

    for (String same : List.of(phone, dashed, spaced)) {
      assertError(send(ISSUE, Map.of("phone", same)), 429, "COMMON_008_TOO_MANY_REQUESTS");
    }
    // 다른 번호는 막지 않는다.
    issue(nextPhone());
  }

  @Test
  void 한_시간에_여섯_번째_요청은_429다() throws Exception {
    String phone = nextPhone();
    for (int i = 0; i < 5; i++) {
      issue(phone);
      skipResendInterval();
    }
    assertError(send(ISSUE, Map.of("phone", phone)), 429, "COMMON_008_TOO_MANY_REQUESTS");
  }

  @Test
  void 이미_가입한_번호인지_알려주지_않는다() throws Exception {
    String phone = nextPhone();
    assertThat(register(signup(verified(phone), phone)).getStatus()).isEqualTo(201);
    skipResendInterval();

    JsonNode joined = data(send(ISSUE, Map.of("phone", phone)));
    JsonNode unknown = data(send(ISSUE, Map.of("phone", nextPhone())));

    assertThat(joined.fieldNames()).toIterable().containsExactlyElementsOf(unknown::fieldNames);
  }

  @Test
  void Redis에는_번호_원문이_남지_않는다() throws Exception {
    String phone = nextPhone();
    Issued issued = issue(phone);

    List<String> stored = new ArrayList<>();
    for (String key : redissonClient.getKeys().getKeysByPattern("*signup:*")) {
      stored.add(key + "=" + redissonClient.getBucket(key, StringCodec.INSTANCE).get());
    }
    assertThat(stored).anyMatch(entry -> entry.startsWith("signup:otp:" + issued.id()));
    assertThat(stored).noneMatch(entry -> entry.contains(phone));
    assertThat(stored).noneMatch(entry -> entry.endsWith("=" + issued.otpCode()));
  }

  @Test
  void 인증이_없거나_끝나지_않았거나_만료됐거나_번호가_다르면_가입되지_않는다() throws Exception {
    String phone = nextPhone();
    Issued unfinished = issue(phone);
    assertSignupRejected(signup(null, phone));
    assertSignupRejected(signup(UUID.randomUUID().toString(), phone));
    assertSignupRejected(signup(unfinished.id(), phone));

    confirm(unfinished.id(), unfinished.otpCode());
    assertSignupRejected(signup(unfinished.id(), nextPhone()));

    String key = "signup:verified:" + unfinished.id();
    assertThat(redissonClient.getBucket(key, StringCodec.INSTANCE).remainTimeToLive())
        .isBetween(590_000L, 600_000L);
    expire(key);
    assertSignupRejected(signup(unfinished.id(), phone));
  }

  @Test
  void 한_번_쓴_인증은_다시_쓸_수_없다() throws Exception {
    String phone = nextPhone();
    String id = verified(phone);
    assertThat(register(signup(id, phone)).getStatus()).isEqualTo(201);

    assertSignupRejected(signup(id, phone));
  }

  @Test
  void 같은_인증으로_동시에_10번_가입해도_한_명만_생긴다() throws Exception {
    String phone = nextPhone();
    String id = verified(phone);
    long before = customerRepository.count();

    List<Integer> statuses =
        race(
            10,
            i -> {
              Map<String, String> body = signup(id, phone);
              return () -> register(body).getStatus();
            });

    assertThat(statuses).filteredOn(status -> status == 201).hasSize(1);
    assertThat(statuses).filteredOn(status -> status == 400).hasSize(9);
    assertThat(customerRepository.count()).isEqualTo(before + 1);
  }

  @Test
  void 가입이_되돌려지면_같은_인증으로_다시_가입할_수_있다() throws Exception {
    String joinedPhone = nextPhone();
    Map<String, String> joined = signup(verified(joinedPhone), joinedPhone);
    assertThat(register(joined).getStatus()).isEqualTo(201);

    String phone = nextPhone();
    String id = verified(phone);
    Map<String, String> duplicate = signup(id, phone);
    duplicate.put("residentRegNo", joined.get("residentRegNo"));
    assertError(register(duplicate), 409, "ACC_001_DUPLICATE_RESIDENT_REG_NO");

    assertThat(register(signup(id, phone)).getStatus()).isEqualTo(201);
  }

  private String nextPhone() {
    return "0107%07d".formatted(SEQUENCE.incrementAndGet());
  }

  private Issued issue(String phone) throws Exception {
    MockHttpServletResponse response = send(ISSUE, Map.of("phone", phone));
    assertThat(response.getStatus()).isEqualTo(201);
    JsonNode data = data(response);
    return new Issued(data.get("verificationId").asText(), data.get("demoOtpCode").asText());
  }

  private String verified(String phone) throws Exception {
    return PhoneVerifications.verified(mockMvc, objectMapper, phone).toString();
  }

  private static String wrong(Issued issued) {
    return issued.otpCode().equals("000000") ? "111111" : "000000";
  }

  private MockHttpServletResponse confirm(String id, String otpCode) throws Exception {
    return send(ISSUE + "/" + id + "/confirm", Map.of("otpCode", otpCode));
  }

  private MockHttpServletResponse register(Map<String, String> body) throws Exception {
    return send("/api/v1/customers", body);
  }

  private Map<String, String> signup(String verificationId, String phone) {
    int number = SEQUENCE.incrementAndGet();
    Map<String, String> body = new LinkedHashMap<>();
    body.put("name", "정민성");
    body.put("loginId", "signup" + number);
    body.put("password", PASSWORD);
    body.put("residentRegNo", "900101" + (1_000_000 + number));
    body.put("birthDate", "1990-01-01");
    body.put("phone", phone);
    body.put("identityVerificationMethod", "FACE_TO_FACE");
    body.put("phoneVerificationId", verificationId);
    return body;
  }

  private void assertSignupRejected(Map<String, String> body) throws Exception {
    assertVerificationRequired(register(body));
    assertThat(customerRepository.findByLoginId(body.get("loginId"))).isEmpty();
  }

  private void assertVerificationRequired(MockHttpServletResponse response) throws Exception {
    assertError(response, 400, "AUTH_006_PHONE_VERIFICATION_REQUIRED");
  }

  private void assertError(MockHttpServletResponse response, int status, String code)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(status);
    assertThat(errorCode(response)).isEqualTo(code);
  }

  private String errorCode(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray()).at("/error/code").asText();
  }

  private JsonNode data(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray()).get("data");
  }

  /** 로그인 전이라 쿠키도 CSRF 헤더도 없이 부른다. */
  private MockHttpServletResponse send(String path, Object body) throws Exception {
    return mockMvc
        .perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json(body)))
        .andReturn()
        .getResponse();
  }

  private void skipResendInterval() {
    redissonClient.getKeys().deleteByPattern("rate:signup:interval:*");
  }

  private void expire(String key) throws InterruptedException {
    redissonClient.getBucket(key, StringCodec.INSTANCE).expire(Duration.ofMillis(1));
    Thread.sleep(20);
  }

  private static <T> List<T> race(int threads, IntFunction<Callable<T>> factory) throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    CyclicBarrier start = new CyclicBarrier(threads);
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        Callable<T> task = factory.apply(i);
        futures.add(
            executor.submit(
                () -> {
                  start.await(10, TimeUnit.SECONDS);
                  return task.call();
                }));
      }
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      executor.shutdownNow();
    }
  }
}
