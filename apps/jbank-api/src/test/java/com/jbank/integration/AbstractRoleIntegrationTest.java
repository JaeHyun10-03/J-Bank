package com.jbank.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.auth.dto.LoginRequest;
import com.jbank.auth.dto.OperatorLoginRequest;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 고객·운영자 권한 검증의 공통 기반. 인증 객체를 넣지 않고 실제 로그인으로 받은 쿠키와 실제 필터체인만 쓴다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
@AutoConfigureMockMvc
abstract class AbstractRoleIntegrationTest {

  static final String JWT_SECRET = "test-secret-key-at-least-32-bytes-long-for-hs256";
  static final String BOOTSTRAP_LOGIN_ID = "bootstrap-operator";
  static final String PASSWORD = "Passw0rd!2345";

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
    // 운영에서 넣는 것과 같은 환경변수 이름으로 최초 운영자를 만든다.
    registry.add("JBANK_OPERATOR_LOGIN_ID", () -> BOOTSTRAP_LOGIN_ID);
    registry.add("JBANK_OPERATOR_PASSWORD", () -> PASSWORD);
  }

  @Autowired protected MockMvc mockMvc;
  @Autowired protected ObjectMapper objectMapper;
  @Autowired protected JdbcTemplate jdbcTemplate;
  @Autowired protected PasswordEncoder passwordEncoder;
  @Autowired protected CustomerRepository customerRepository;
  @Autowired protected AccountRepository accountRepository;

  // 최초 운영자가 1번을 쓴다. 고객 번호를 따서 만드는 운영자와 겹치지 않게 고객은 1000번대부터 시작한다.
  @BeforeEach
  void separateCustomerIds() {
    jdbcTemplate.execute(
        "select setval('customers_customer_id_seq', greatest(1000, (select last_value from customers_customer_id_seq)))");
  }

  /** 로그인으로 받은 토큰 쿠키와 CSRF 쿠키 한 쌍. */
  record Session(Long id, Cookie token, Cookie refresh, Cookie csrf) {}

  protected Session loginCustomer(Customer customer) throws Exception {
    var response =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json(new LoginRequest(customer.getLoginId(), PASSWORD))))
            .andReturn()
            .getResponse();
    return new Session(
        customer.getCustomerId(),
        response.getCookie("access_token"),
        response.getCookie("refresh_token"),
        response.getCookie("XSRF-TOKEN"));
  }

  protected Session loginOperator(Long operatorId, String loginId) throws Exception {
    var response =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post("/api/v1/admin/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json(new OperatorLoginRequest(loginId, PASSWORD))))
            .andReturn()
            .getResponse();
    return new Session(
        operatorId,
        response.getCookie("operator_token"),
        null,
        response.getCookie("OPERATOR-XSRF-TOKEN"));
  }

  /** 번호가 같은 고객이 있는 운영자를 만든다. 두 번호가 섞여 해석되면 고객 데이터가 드러나는 조건이다. */
  protected Session loginOperatorWithSameIdAs(Customer customer) throws Exception {
    Long id = customer.getCustomerId();
    String loginId = saveOperator(id);
    return loginOperator(id, loginId);
  }

  protected String saveOperator(Long operatorId) {
    String loginId = "op-" + UUID.randomUUID();
    jdbcTemplate.update(
        "insert into operators (operator_id, login_id, password_hash, status, role) values (?, ?, ?, 'ACTIVE', 'ADMIN')",
        operatorId,
        loginId,
        passwordEncoder.encode(PASSWORD));
    return loginId;
  }

  protected static MockHttpServletRequestBuilder withSession(
      MockHttpServletRequestBuilder request, Session session) {
    return request
        .cookie(session.token(), session.csrf())
        .header("X-CSRF-TOKEN", session.csrf().getValue());
  }

  protected String json(Object value) throws Exception {
    return objectMapper.writeValueAsString(value);
  }

  protected Customer saveCustomer(KycGrade kycGrade) {
    return customerRepository.saveAndFlush(
        new Customer(
            "정민성",
            "user-" + UUID.randomUUID(),
            passwordEncoder.encode(PASSWORD),
            "900101-1234567",
            "hash-" + UUID.randomUUID(),
            LocalDate.of(1990, 1, 1),
            "010-1234-5678",
            "서울특별시 강남구",
            "회사원",
            IdentityVerificationMethod.FACE_TO_FACE,
            OffsetDateTime.now(),
            kycGrade,
            kycGrade == KycGrade.EDD ? RiskLevel.HIGH : RiskLevel.LOW,
            "가입 때 적은 목적",
            "가입 때 적은 원천",
            CustomerStatus.ACTIVE));
  }

  protected Account saveAccount(Long customerId, String balance) {
    return accountRepository.saveAndFlush(
        new Account(
            "110-" + UUID.randomUUID().toString().substring(0, 12),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            new BigDecimal(balance),
            BigDecimal.ZERO,
            OffsetDateTime.now()));
  }
}
