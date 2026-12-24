package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;

/** Redis가 응답하지 않으면 인증과 횟수 제한을 통과시키지 않고 503으로 거절하는지 확인한다. 다른 시험에 영향을 주지 않게 Redis를 따로 띄운다. */
class RedisOutageIntegrationTest extends AbstractRoleIntegrationTest {

  private static final GenericContainer<?> OWN_REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  static {
    OWN_REDIS.start();
  }

  @DynamicPropertySource
  static void useOwnRedis(DynamicPropertyRegistry registry) {
    // 같은 이름은 부모가 등록한 값이 이긴다. url은 host·port보다 먼저 쓰인다.
    registry.add(
        "spring.data.redis.url",
        () -> "redis://%s:%d".formatted(OWN_REDIS.getHost(), OWN_REDIS.getMappedPort(6379)));
    registry.add("spring.data.redis.timeout", () -> "300ms");
  }

  @AfterAll
  static void stopOwnRedis() {
    OWN_REDIS.stop();
  }

  @Test
  void Redis가_멈추면_503이고_아무것도_만들지_않는다() throws Exception {
    // 로그인은 Redis에 갱신 토큰을 저장하므로 멈추기 전에 한다.
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Session session = loginCustomer(customer);
    String senderNumber = saveAccount(customer.getCustomerId(), "0.00").getAccountNumber();
    String receiverNumber = saveAccount(customer.getCustomerId(), "0.00").getAccountNumber();
    MockHttpServletResponse pending =
        send(withSession(post("/api/v1/scheduled-transfers"), session)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(json(schedule(senderNumber, receiverNumber, "10000000.01"))))
            .join();
    assertThat(pending.getStatus()).isEqualTo(202);
    String pendingId =
        objectMapper
            .readTree(pending.getContentAsByteArray())
            .at("/data/scheduledTransferId")
            .asText();
    long customers = customerRepository.count();
    pause();
    try {
      List<CompletableFuture<MockHttpServletResponse>> responses =
          requests(session, senderNumber, receiverNumber, pendingId).stream()
              .map(this::send)
              .toList();
      for (CompletableFuture<MockHttpServletResponse> future : responses) {
        MockHttpServletResponse response = future.join();
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("COMMON_009_SERVICE_UNAVAILABLE");
      }
    } finally {
      unpause();
    }
    assertThat(customerRepository.count()).isEqualTo(customers);
    assertThat(
            jdbcTemplate.queryForObject(
                "select string_agg(scheduled_transfer_id || ' ' || status, ',')"
                    + " from scheduled_transfers where customer_id = ?",
                String.class,
                customer.getCustomerId()))
        .as("새 예약은 없고, 인증을 기다리던 예약은 그대로 남는다")
        .isEqualTo(pendingId + " PENDING_OTP");
  }

  private List<MockHttpServletRequestBuilder> requests(
      Session session, String senderNumber, String receiverNumber, String pendingId)
      throws Exception {
    Map<String, String> signup = new HashMap<>();
    signup.put("name", "정민성");
    signup.put("loginId", "outage01");
    signup.put("password", PASSWORD);
    signup.put("residentRegNo", "9001011999999");
    signup.put("birthDate", "1990-01-01");
    signup.put("phone", "01012345678");
    signup.put("identityVerificationMethod", "FACE_TO_FACE");
    signup.put("phoneVerificationId", UUID.randomUUID().toString());
    String verifications = "/api/v1/customers/phone-verifications";
    return List.of(
        withSession(post("/api/v1/transfers/recipient-lookups"), session)
            .content(json(Map.of("accountNumber", receiverNumber))),
        withSession(post("/api/v1/scheduled-transfers"), session)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .content(json(schedule(senderNumber, receiverNumber, "1000"))),
        withSession(
                post("/api/v1/scheduled-transfers/" + pendingId + "/otp-verifications"), session)
            .content(json(Map.of("otpCode", "123456"))),
        post(verifications).content(json(Map.of("phone", "01012345678"))),
        post(verifications + "/" + UUID.randomUUID() + "/confirm")
            .content(json(Map.of("otpCode", "123456"))),
        post("/api/v1/customers").content(json(signup)));
  }

  private static Map<String, Object> schedule(String from, String to, String amount) {
    return Map.of(
        "fromAccountNumber",
        from,
        "toAccountNumber",
        to,
        "amount",
        amount,
        "repeatType",
        "ONCE",
        "startDate",
        LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(2));
  }

  private CompletableFuture<MockHttpServletResponse> send(MockHttpServletRequestBuilder request) {
    return CompletableFuture.supplyAsync(
        () -> {
          try {
            return mockMvc
                .perform(request.contentType(MediaType.APPLICATION_JSON))
                .andReturn()
                .getResponse();
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  private static void pause() {
    OWN_REDIS.getDockerClient().pauseContainerCmd(OWN_REDIS.getContainerId()).exec();
  }

  private static void unpause() {
    OWN_REDIS.getDockerClient().unpauseContainerCmd(OWN_REDIS.getContainerId()).exec();
  }
}
