package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.dto.AccountStatusChangeRequest;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.dto.EddRegisterRequest;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.transfer.dto.DepositRequest;
import com.jbank.transfer.dto.OtpVerificationRequest;
import com.jbank.transfer.dto.TransferRequest;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 역할×경로 접근 결과와, 거절된 요청이 데이터를 바꾸지 않는지 실제 쿠키로 확인한다(REQ-02·03·05·06). */
class RoleAccessIntegrationTest extends AbstractRoleIntegrationTest {

  private static final List<String> TABLES =
      List.of(
          "customers",
          "accounts",
          "transactions",
          "ledger_entries",
          "product_contracts",
          "customer_risk_assessment_history",
          "scheduled_transfers",
          "scheduled_transfer_runs",
          "audit_log",
          "operators");

  private Customer customer;
  private Account account;
  private Account receiver;
  private Session customerSession;

  /** 고객과 번호가 같은 운영자. 번호가 섞여 해석되면 고객 API가 성공해 버리는 조건이다. */
  private Session operatorSession;

  @BeforeEach
  void setUp() throws Exception {
    customer = saveCustomer(KycGrade.GENERAL);
    account = saveAccount(customer.getCustomerId(), "100000.00");
    receiver = saveAccount(customer.getCustomerId(), "0.00");
    customerSession = loginCustomer(customer);
    operatorSession = loginOperatorWithSameIdAs(customer);
  }

  @Test
  void 운영자_경로는_미인증_401_고객_403_운영자만_성공한다() throws Exception {
    for (Supplier<MockHttpServletRequestBuilder> request : operatorRequests().values()) {
      Map<String, String> before = snapshot();
      // CSRF 값이 없어도 인증·역할을 먼저 판정한다.
      expectError(mockMvc.perform(request.get()), 401, "COMMON_002_UNAUTHORIZED");
      expectError(
          mockMvc.perform(request.get().cookie(customerSession.token())),
          403,
          "COMMON_003_FORBIDDEN");
      expectError(
          mockMvc.perform(withSession(request.get(), customerSession)),
          403,
          "COMMON_003_FORBIDDEN");
      assertThat(snapshot()).isEqualTo(before);

      mockMvc
          .perform(withSession(request.get(), operatorSession))
          .andExpect(status().is2xxSuccessful());
    }
  }

  @Test
  void 경로를_퍼센트_인코딩해도_고객은_운영자_경로에_들어가지_못한다() throws Exception {
    mockMvc
        .perform(
            get(URI.create("/api/v1/%61dmin/audit-logs"))
                .cookie(customerSession.token(), customerSession.csrf()))
        .andExpect(status().isForbidden());
  }

  @Test
  void 고객_경로는_미인증이면_401이고_번호가_같은_운영자도_거절한다() throws Exception {
    Map<String, Supplier<MockHttpServletRequestBuilder>> requests = customerRequests();
    for (Map.Entry<String, Supplier<MockHttpServletRequestBuilder>> entry : requests.entrySet()) {
      Supplier<MockHttpServletRequestBuilder> request = entry.getValue();
      Map<String, String> before = snapshot();
      Cookie csrf = customerSession.csrf();

      expectError(
          mockMvc.perform(request.get().cookie(csrf).header("X-CSRF-TOKEN", csrf.getValue())),
          401,
          "COMMON_002_UNAUTHORIZED");
      int operatorOnly =
          mockMvc
              .perform(withSession(request.get(), operatorSession))
              .andReturn()
              .getResponse()
              .getStatus();
      assertThat(operatorOnly).as(entry.getKey()).isIn(401, 403);
      // 고객용 CSRF 값까지 맞춰도 운영자 토큰은 고객으로 인증되지 않는다.
      expectError(
          mockMvc.perform(
              request
                  .get()
                  .cookie(operatorSession.token(), csrf)
                  .header("X-CSRF-TOKEN", csrf.getValue())),
          401,
          "COMMON_002_UNAUTHORIZED");
      expectError(
          mockMvc.perform(
              request
                  .get()
                  .cookie(new Cookie("access_token", operatorSession.token().getValue()), csrf)
                  .header("X-CSRF-TOKEN", csrf.getValue())),
          401,
          "COMMON_002_UNAUTHORIZED");
      assertThat(snapshot()).as(entry.getKey()).isEqualTo(before);
    }
    // 같은 요청이 고객에게는 성공해야 위 거절이 권한 때문임을 알 수 있다.
    for (Map.Entry<String, Supplier<MockHttpServletRequestBuilder>> entry : requests.entrySet()) {
      assertThat(
              mockMvc
                  .perform(withSession(entry.getValue().get(), customerSession))
                  .andReturn()
                  .getResponse()
                  .getStatus())
          .as(entry.getKey())
          .isBetween(200, 299);
    }
  }

  @Test
  void 고객의_상태변경_요청은_CSRF_헤더가_없으면_403이고_아무것도_바뀌지_않는다() throws Exception {
    Map<String, Supplier<MockHttpServletRequestBuilder>> requests = customerRequests();
    Map<String, String> before = snapshot();
    for (String name : List.of("예금주 조회", "예약 취소", "예약 등록", "이체")) {
      expectError(
          mockMvc.perform(
              requests.get(name).get().cookie(customerSession.token(), customerSession.csrf())),
          403,
          "COMMON_007_CSRF_TOKEN_INVALID");
    }
    assertThat(snapshot()).isEqualTo(before);
  }

  // 고객도 조건이 맞아야 성공하는 세 경로. 성공은 EDD 시험과 인증번호 시험에서 확인한다.
  @Test
  void 운영자는_번호가_같은_고객의_EDD와_이체_인증도_할_수_없다() throws Exception {
    Cookie csrf = customerSession.csrf();
    List<Supplier<MockHttpServletRequestBuilder>> requests =
        List.of(
            () -> edd(customer.getCustomerId()),
            () ->
                body(
                    post("/api/v1/transfers/1/otp-verifications"),
                    new OtpVerificationRequest("123456")),
            () ->
                body(
                    post("/api/v1/scheduled-transfers/1/otp-verifications"),
                    new OtpVerificationRequest("123456")));
    Map<String, String> before = snapshot();

    for (Supplier<MockHttpServletRequestBuilder> request : requests) {
      for (String cookieName : List.of("operator_token", "access_token")) {
        expectError(
            mockMvc.perform(
                request
                    .get()
                    .cookie(new Cookie(cookieName, operatorSession.token().getValue()), csrf)
                    .header("X-CSRF-TOKEN", csrf.getValue())),
            401,
            "COMMON_002_UNAUTHORIZED");
      }
    }
    assertThat(snapshot()).isEqualTo(before);
  }

  @Test
  void 토큰을_다른_쿠키에_넣으면_운영자_경로에서도_401이다() throws Exception {
    for (Supplier<MockHttpServletRequestBuilder> request : operatorRequests().values()) {
      expectError(
          mockMvc.perform(
              request
                  .get()
                  .cookie(new Cookie("operator_token", customerSession.token().getValue()))),
          401,
          "COMMON_002_UNAUTHORIZED");
      expectError(
          mockMvc.perform(
              request.get().cookie(new Cookie("access_token", operatorSession.token().getValue()))),
          401,
          "COMMON_002_UNAUTHORIZED");
    }
  }

  @Test
  void 상태변경은_운영자용_CSRF_쿠키와_헤더가_같아야_한다() throws Exception {
    Map<String, String> before = snapshot();

    expectError(
        mockMvc.perform(suspend().cookie(operatorSession.token())),
        403,
        "COMMON_007_CSRF_TOKEN_INVALID");
    expectError(
        mockMvc.perform(
            suspend()
                .cookie(operatorSession.token(), operatorSession.csrf())
                .header("X-CSRF-TOKEN", "다른-값")),
        403,
        "COMMON_007_CSRF_TOKEN_INVALID");
    // 고객용 CSRF 쌍으로는 운영자 요청을 통과시키지 않는다.
    expectError(
        mockMvc.perform(
            suspend()
                .cookie(operatorSession.token(), customerSession.csrf())
                .header("X-CSRF-TOKEN", customerSession.csrf().getValue())),
        403,
        "COMMON_007_CSRF_TOKEN_INVALID");

    assertThat(snapshot()).isEqualTo(before);
  }

  @Test
  void 두_쿠키가_함께_있으면_경로에_맞는_쪽으로_인증한다() throws Exception {
    Cookie[] both = {
      customerSession.token(),
      customerSession.csrf(),
      operatorSession.token(),
      operatorSession.csrf()
    };

    mockMvc
        .perform(suspend().cookie(both).header("X-CSRF-TOKEN", operatorSession.csrf().getValue()))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/api/v1/accounts/" + account.getAccountId()).cookie(both))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.customerId").value(customer.getCustomerId().toString()));
  }

  @Test
  void 운영자가_로그아웃하면_고객_쿠키가_함께_있어도_운영자_경로는_401이고_고객_요청은_된다() throws Exception {
    mockMvc
        .perform(withSession(post("/api/v1/admin/auth/logout"), operatorSession))
        .andExpect(status().isNoContent());

    expectError(
        mockMvc.perform(
            get("/api/v1/admin/audit-logs")
                .cookie(operatorSession.token(), customerSession.token())),
        401,
        "COMMON_002_UNAUTHORIZED");
    mockMvc.perform(withSession(deposit(), customerSession)).andExpect(status().isCreated());
  }

  @Test
  void 고객이_로그아웃해도_운영자의_변경_요청은_된다() throws Exception {
    var response =
        mockMvc
            .perform(withSession(post("/api/v1/auth/logout"), customerSession))
            .andExpect(status().isNoContent())
            .andReturn()
            .getResponse();

    assertThat(response.getCookie("OPERATOR-XSRF-TOKEN")).isNull();
    assertThat(response.getCookie("operator_token")).isNull();
    mockMvc.perform(withSession(suspend(), operatorSession)).andExpect(status().isOk());
  }

  @Test
  void 운영자_토큰으로_재발급을_요청해도_번호가_같은_고객의_갱신_토큰은_유지된다() throws Exception {
    Cookie csrf = customerSession.csrf();
    expectError(
        mockMvc.perform(
            post("/api/v1/auth/refresh")
                .cookie(new Cookie("refresh_token", operatorSession.token().getValue()), csrf)
                .header("X-CSRF-TOKEN", csrf.getValue())),
        401,
        "AUTH_003_REFRESH_TOKEN_INVALID");

    mockMvc
        .perform(
            post("/api/v1/auth/refresh")
                .cookie(customerSession.refresh(), csrf)
                .header("X-CSRF-TOKEN", csrf.getValue()))
        .andExpect(status().isOk());
  }

  // 배포 전에 발급된 고객 토큰에는 종류 표시가 없다. 배포했다고 로그인이 풀리면 안 된다.
  @Test
  void 종류_표시가_없는_기존_고객_토큰도_그대로_쓸_수_있다() throws Exception {
    String oldToken =
        Jwts.builder()
            .subject(customer.getCustomerId().toString())
            .issuedAt(Date.from(Instant.now()))
            .expiration(Date.from(Instant.now().plusSeconds(60)))
            .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
            .compact();

    mockMvc
        .perform(
            get("/api/v1/accounts/" + account.getAccountId())
                .cookie(new Cookie("access_token", oldToken)))
        .andExpect(status().isOk());
  }

  @Test
  void 운영자가_상태를_바꾸면_감사로그에_그_운영자가_남는다() throws Exception {
    mockMvc.perform(withSession(suspend(), operatorSession)).andExpect(status().isOk());

    assertThat(accountStatus()).isEqualTo("SUSPENDED");
    assertThat(statusChangeActors(account.getAccountId()))
        .containsExactly("OPERATOR:" + operatorSession.id());
  }

  @Test
  void 허용되지_않는_전이는_409이고_감사로그도_남지_않는다() throws Exception {
    expectError(
        mockMvc.perform(withSession(changeStatus(AccountStatus.CLOSED), operatorSession)),
        409,
        "ACC_007_INVALID_STATUS_TRANSITION");

    assertThat(accountStatus()).isEqualTo("ACTIVE");
    assertThat(statusChangeActors(account.getAccountId())).isEmpty();
  }

  @Test
  void 고객이_직접_해지하면_감사로그에_그_고객이_남는다() throws Exception {
    mockMvc
        .perform(
            withSession(delete("/api/v1/accounts/" + receiver.getAccountId()), customerSession))
        .andExpect(status().isOk());

    assertThat(statusChangeActors(receiver.getAccountId()))
        .containsExactly("CUSTOMER:" + customer.getCustomerId());
  }

  @Test
  void EDD는_본인만_등록하고_심사_주체를_고객으로_남긴다() throws Exception {
    Customer highRisk = saveCustomer(KycGrade.EDD);
    Map<String, String> before = snapshot();

    // 있는 고객이든 없는 고객이든 응답이 같아야 존재 여부를 알 수 없다.
    String other =
        expectError(
            mockMvc.perform(withSession(edd(highRisk.getCustomerId()), customerSession)),
            403,
            "COMMON_003_FORBIDDEN");
    String missing =
        expectError(
            mockMvc.perform(withSession(edd(999_999_999L), customerSession)),
            403,
            "COMMON_003_FORBIDDEN");
    assertThat(missing).isEqualTo(other);
    assertThat(snapshot()).isEqualTo(before);

    Session own = loginCustomer(highRisk);
    mockMvc.perform(withSession(edd(highRisk.getCustomerId()), own)).andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForList(
                "select assessed_by from customer_risk_assessment_history where customer_id = ?",
                String.class,
                highRisk.getCustomerId()))
        .containsExactly("CUSTOMER");
  }

  private Map<String, Supplier<MockHttpServletRequestBuilder>> operatorRequests() {
    Map<String, Supplier<MockHttpServletRequestBuilder>> requests = new LinkedHashMap<>();
    requests.put("감사로그", () -> get("/api/v1/admin/audit-logs"));
    requests.put("이상거래", () -> get("/api/v1/admin/suspicious-transactions"));
    requests.put("상태변경", this::suspend);
    return requests;
  }

  /** 고객이 순서대로 실행하면 모두 성공하는 요청들. 가입 전에 입금이 먼저 와야 한다. */
  private Map<String, Supplier<MockHttpServletRequestBuilder>> customerRequests() {
    String productCode = "ROLE-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)"
            + " values (?, '권한 검증용', 0.0300, 1000, 12)",
        productCode);
    String accountUrl = "/api/v1/accounts/" + account.getAccountId();
    String customerUrl = "/api/v1/customers/" + customer.getCustomerId();
    Map<String, Supplier<MockHttpServletRequestBuilder>> requests = new LinkedHashMap<>();
    requests.put("계좌 상세", () -> get(accountUrl));
    requests.put("잔액", () -> get(accountUrl + "/balance"));
    requests.put("거래내역", () -> get(accountUrl + "/transactions"));
    requests.put("계좌 목록", () -> get(customerUrl + "/accounts"));
    requests.put("계약 목록", () -> get(customerUrl + "/contracts"));
    requests.put("받지 못한 돈", () -> get(customerUrl + "/contracts/unpaid"));
    Account closing = saveAccount(customer.getCustomerId(), "0.00");
    requests.put("해지", () -> delete("/api/v1/accounts/" + closing.getAccountId()));
    requests.put("입금", this::deposit);
    requests.put(
        "출금",
        () ->
            body(post(accountUrl + "/withdraw"), new DepositRequest(new BigDecimal("1000"), "ATM"))
                .header("Idempotency-Key", UUID.randomUUID().toString()));
    requests.put(
        "이체",
        () ->
            body(
                    post("/api/v1/transfers"),
                    new TransferRequest(
                        account.getAccountNumber(),
                        receiver.getAccountNumber(),
                        new BigDecimal("1000"),
                        null))
                .header("Idempotency-Key", UUID.randomUUID().toString()));
    requests.put(
        "예금주 조회",
        () ->
            body(
                post("/api/v1/transfers/recipient-lookups"),
                Map.of("accountNumber", receiver.getAccountNumber())));
    requests.put("최근 받는 계좌", () -> get("/api/v1/transfers/recent-recipients"));
    String scheduledUrl = "/api/v1/scheduled-transfers";
    Long scheduledId = saveScheduledTransfer();
    requests.put("예약 목록", () -> get(scheduledUrl));
    requests.put("예약 상세", () -> get(scheduledUrl + "/" + scheduledId));
    requests.put("예약 결과", () -> get(scheduledUrl + "/" + scheduledId + "/runs"));
    requests.put("예약 취소", () -> post(scheduledUrl + "/" + scheduledId + "/cancel"));
    requests.put(
        "예약 등록",
        () ->
            body(
                    post(scheduledUrl),
                    Map.of(
                        "fromAccountNumber", account.getAccountNumber(),
                        "toAccountNumber", receiver.getAccountNumber(),
                        "amount", "1000",
                        "repeatType", "ONCE",
                        "startDate", LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(2)))
                .header("Idempotency-Key", UUID.randomUUID().toString()));
    requests.put(
        "상품 가입",
        () ->
            body(
                    post("/api/v1/products/" + productCode + "/subscriptions"),
                    new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("1000")))
                .header("Idempotency-Key", UUID.randomUUID().toString()));
    return requests;
  }

  private Long saveScheduledTransfer() {
    return jdbcTemplate.queryForObject(
        "insert into scheduled_transfers (customer_id, from_account_id, to_account_id, amount,"
            + " repeat_type, start_date, status, next_due_date, next_run_at, activated_at,"
            + " idempotency_key, created_at, updated_at)"
            + " values (?, ?, ?, 1000, 'ONCE', '2099-01-01', 'ACTIVE', '2099-01-01',"
            + " '2099-01-01T00:00:00Z', now(), ?, now(), now()) returning scheduled_transfer_id",
        Long.class,
        customer.getCustomerId(),
        account.getAccountId(),
        receiver.getAccountId(),
        UUID.randomUUID().toString());
  }

  private MockHttpServletRequestBuilder deposit() {
    return body(
            post("/api/v1/accounts/" + account.getAccountId() + "/deposit"),
            new DepositRequest(new BigDecimal("1000"), "ATM"))
        .header("Idempotency-Key", UUID.randomUUID().toString());
  }

  private MockHttpServletRequestBuilder suspend() {
    return changeStatus(AccountStatus.SUSPENDED);
  }

  private MockHttpServletRequestBuilder changeStatus(AccountStatus target) {
    return body(
        patch("/api/v1/accounts/" + account.getAccountId() + "/status"),
        new AccountStatusChangeRequest(target, "이상거래 의심"));
  }

  private MockHttpServletRequestBuilder edd(Long customerId) {
    return body(
        post("/api/v1/customers/" + customerId + "/edd"),
        new EddRegisterRequest("해외 송금", "임대소득", "DOC-1"));
  }

  private MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object body) {
    try {
      return request.contentType(MediaType.APPLICATION_JSON).content(json(body));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private String expectError(ResultActions result, int status, String code) throws Exception {
    String body =
        result
            .andExpect(status().is(status))
            .andExpect(jsonPath("$.error.code").value(code))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(body).get("error").toString();
  }

  private String accountStatus() {
    return jdbcTemplate.queryForObject(
        "select status from accounts where account_id = ?", String.class, account.getAccountId());
  }

  private List<String> statusChangeActors(Long accountId) {
    return jdbcTemplate.queryForList(
        "select actor_type || ':' || actor_id from audit_log"
            + " where event_type = 'ACCOUNT_STATUS_CHANGED' and target_id = ?",
        String.class,
        accountId.toString());
  }

  /** 표마다 행 수와 내용 해시. 거절된 요청 뒤에 하나라도 바뀌면 달라진다. */
  private Map<String, String> snapshot() {
    return TABLES.stream()
        .collect(
            Collectors.toMap(
                table -> table,
                table ->
                    jdbcTemplate.queryForObject(
                        "select count(*) || ':' || coalesce(md5(string_agg(t::text, '|' order by t::text)), '') from "
                            + table
                            + " t",
                        String.class)));
  }
}
