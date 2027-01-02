package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.batch.interest.MaturedContractInterestItemProcessor;
import com.jbank.batch.interest.MaturedContractInterestItemWriter;
import com.jbank.common.event.CustomerGradeChangedEvent;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.testsupport.Race;
import com.jbank.transfer.service.TransferService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** 행동마다 감사 기록이 정해진 행위자·대상·요청 번호로 남고, 함께 커밋해야 하는 기록은 실패할 때 업무도 되돌리는지 본다. */
class AuditTrailIntegrationTest extends AbstractRoleIntegrationTest {

  record Entry(
      String eventType,
      String actorType,
      String actorId,
      String targetType,
      String targetId,
      String detail,
      String requestId) {}

  @Autowired private TransferService transferService;
  @Autowired private MaturedContractInterestItemWriter maturityWriter;
  @Autowired private MaturedContractInterestItemProcessor maturityProcessor;
  @Autowired private ProductContractRepository contractRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;

  private Customer customer;
  private Account account;
  private Account receiver;
  private Session session;
  private long lastLogId;

  @BeforeEach
  void setUp() throws Exception {
    customer = saveCustomer(KycGrade.GENERAL);
    account = saveAccount(customer.getCustomerId(), "100000.00");
    receiver = saveAccount(customer.getCustomerId(), "0.00");
    session = loginCustomer(customer);
    lastLogId =
        jdbcTemplate.queryForObject("select coalesce(max(log_id), 0) from audit_log", Long.class);
  }

  @AfterEach
  void allowAuditInserts() {
    jdbcTemplate.execute("drop trigger if exists reject_audit on audit_log");
  }

  @Test
  void 입금_출금_이체는_고객과_요청_번호를_한_건씩_남긴다() throws Exception {
    for (String path : List.of("/deposit", "/withdraw")) {
      String key = UUID.randomUUID().toString();
      MockHttpServletResponse response = send(cash(path, key), 201);
      // 같은 키로 다시 보낸 요청은 새로 처리한 것이 아니라 기록하지 않는다.
      send(cash(path, key), 201);

      assertThat(newEntries())
          .containsExactly(
              new Entry(
                  path.equals("/deposit") ? "DEPOSIT_COMPLETED" : "WITHDRAWAL_COMPLETED",
                  "CUSTOMER",
                  customer.getCustomerId().toString(),
                  "TRANSACTION",
                  data(response).path("transactionId").asText(),
                  "{\"amount\": \"1000\", \"accountId\": \"" + account.getAccountId() + "\"}",
                  response.getHeader("X-Request-Id")));
    }

    MockHttpServletResponse response = send(transfer(), 201);
    Entry entry = onlyNewEntry();
    assertThat(entry.eventType()).isEqualTo("TRANSFER_COMPLETED");
    assertThat(entry.actorType()).isEqualTo("CUSTOMER");
    assertThat(entry.actorId()).isEqualTo(customer.getCustomerId().toString());
    assertThat(entry.targetId()).isEqualTo(data(response).path("transactionId").asText());
    assertThat(entry.requestId()).isNotBlank().isEqualTo(response.getHeader("X-Request-Id"));
  }

  @Test
  void 예약_실행과_만기_지급은_시스템이고_요청_번호가_없다() throws Exception {
    transactionTemplate.executeWithoutResult(
        status ->
            transferService.executeScheduled(
                account.getAccountId(),
                receiver.getAccountId(),
                new BigDecimal("1000"),
                UUID.randomUUID().toString(),
                null));
    assertSystem(onlyNewEntry(), "TRANSFER_COMPLETED");

    payMaturity(saveContract());
    List<Entry> entries = newEntries();
    assertThat(entries)
        .extracting(Entry::eventType)
        .containsExactly("MATURITY_PRINCIPAL_PAID", "INTEREST_PAID");
    entries.forEach(entry -> assertSystem(entry, entry.eventType()));
  }

  @Test
  void 기록하지_못하면_돈의_이동도_되돌린다() throws Exception {
    Long contractId = saveContract();
    rejectAuditInserts();
    String before = money();

    send(cash("/deposit", UUID.randomUUID().toString()), 500);
    send(cash("/withdraw", UUID.randomUUID().toString()), 500);
    send(transfer(), 500);
    assertThatThrownBy(() -> payMaturity(contractId)).isInstanceOf(RuntimeException.class);

    assertThat(money()).isEqualTo(before);
    assertThat(newEntries()).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "select status from product_contracts where contract_id = ?",
                String.class,
                contractId))
        .isEqualTo("ACTIVE");
  }

  @Test
  void 상태_변경은_한_사람을_남기고_기록하지_못하면_되돌린다() throws Exception {
    Session operator = loginOperatorWithSameIdAs(customer);
    newEntries();

    sendAs(operator, changeStatus("SUSPENDED"), 200);
    Entry entry = onlyNewEntry();
    assertThat(entry.eventType()).isEqualTo("ACCOUNT_STATUS_CHANGED");
    assertThat(entry.actorType()).isEqualTo("OPERATOR");
    assertThat(entry.actorId()).isEqualTo(operator.id().toString());
    assertThat(entry.targetId()).isEqualTo(account.getAccountId().toString());

    rejectAuditInserts();
    sendAs(operator, changeStatus("DORMANT"), 500);
    send(delete("/api/v1/accounts/" + receiver.getAccountId()), 500);
    assertThat(
            jdbcTemplate.queryForList(
                "select status from accounts where account_id in (?, ?) order by account_id",
                String.class,
                account.getAccountId(),
                receiver.getAccountId()))
        .containsExactly("SUSPENDED", "ACTIVE");
    assertThatThrownBy(() -> changeGrade()).isInstanceOf(RuntimeException.class);
  }

  /** 이벤트 표에서 "함께 커밋"인 운영 업무 전체. 하나라도 기록 없이 남거나 자료를 주면 실패한다. */
  @Test
  void 기록하지_못하면_운영_업무는_되돌리고_개인정보는_주지_않는다() throws Exception {
    Session admin = loginOperatorWithSameIdAs(customer);
    Session other = loginOperatorWithSameIdAs(saveCustomer(KycGrade.GENERAL));
    String operators = "/api/v1/admin/operators";
    String releases = "/api/v1/admin/release-requests/";
    String accounts = "/api/v1/admin/accounts/";
    sendAs(admin, changeStatus("SUSPENDED"), 200);
    Long pending =
        jdbcTemplate.queryForObject(
            "insert into account_release_requests (account_id, status, reason, requested_by, requested_at)"
                + " values (?, 'PENDING', '확인', ?, now()) returning release_request_id",
            Long.class,
            account.getAccountId(),
            admin.id());
    jdbcTemplate.update(
        "update accounts set status = 'SUSPENDED' where account_id = ?", receiver.getAccountId());
    Long open = saveSuspicious("OPEN", null);
    Long investigating = saveSuspicious("INVESTIGATING", admin.id());
    Map<String, String> reason = Map.of("reason", "사유");
    Map<String, String> temporary = Map.of("temporaryPassword", "Temporary-pass-1");
    String target = operators + "/" + other.id();

    Map<String, MockHttpServletRequestBuilder> byAdmin = new java.util.LinkedHashMap<>();
    byAdmin.put(
        "해제 요청",
        post(accounts + receiver.getAccountId() + "/release-requests").content(json(reason)));
    byAdmin.put("해제 취소", post(releases + pending + "/cancel"));
    byAdmin.put("담당", post("/api/v1/admin/suspicious-transactions/" + open + "/assign"));
    byAdmin.put(
        "결론",
        post("/api/v1/admin/suspicious-transactions/" + investigating + "/conclude")
            .content(json(Map.of("result", "CLEARED", "memo", "정상"))));
    byAdmin.put(
        "운영자 추가",
        post(operators)
            .content(
                json(
                    Map.of(
                        "loginId",
                        "never-saved",
                        "role",
                        "VIEWER",
                        "temporaryPassword",
                        "Temporary-pass-1"))));
    byAdmin.put("역할", patch(target + "/role").content(json(Map.of("role", "VIEWER"))));
    byAdmin.put("중지", patch(target + "/status").content(json(Map.of("status", "DISABLED"))));
    byAdmin.put("초기화", post(target + "/password-reset").content(json(temporary)));
    byAdmin.put(
        "비밀번호 변경",
        post("/api/v1/admin/me/password")
            .content(
                json(Map.of("currentPassword", PASSWORD, "newPassword", "Changed-pass-1234"))));
    byAdmin.put("고객 검색", post("/api/v1/admin/customers/search").content("{}"));
    byAdmin.put("고객 상세", get("/api/v1/admin/customers/" + customer.getCustomerId()));
    byAdmin.put("계좌 상세", get(accounts + account.getAccountId()));
    byAdmin.put("거래내역", get(accounts + account.getAccountId() + "/transactions"));
    byAdmin.put("이상거래 목록", get("/api/v1/admin/suspicious-transactions"));
    byAdmin.put("승인 목록", get("/api/v1/admin/release-requests"));
    Map<String, MockHttpServletRequestBuilder> byOther = new java.util.LinkedHashMap<>();
    byOther.put("승인", post(releases + pending + "/approve"));
    byOther.put("반려", post(releases + pending + "/reject").content(json(reason)));

    String before = operationalState();
    rejectAuditInserts();
    for (var request : byAdmin.entrySet()) {
      rejected(admin, request.getKey(), request.getValue());
    }
    for (var request : byOther.entrySet()) {
      rejected(other, request.getKey(), request.getValue());
    }

    assertThat(operationalState()).isEqualTo(before);
  }

  private void rejected(Session operator, String name, MockHttpServletRequestBuilder request)
      throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(withSession(request.contentType(MediaType.APPLICATION_JSON), operator))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).as(name).isEqualTo(500);
    assertThat(response.getContentAsString()).as(name).doesNotContain(customer.getName());
  }

  private Long saveSuspicious(String status, Long assignedTo) {
    return jdbcTemplate.queryForObject(
        "with t as (insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('WITHDRAWAL', ?, 1, ?, 'COMPLETED') returning transaction_id)"
            + " insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at,"
            + " case_status, assigned_to) select transaction_id, ?, 'RAPID_REPEATED_TRANSFER', 1, '탐지', now(), ?, ? from t"
            + " returning suspicious_transaction_id",
        Long.class,
        account.getAccountId(),
        UUID.randomUUID().toString(),
        account.getAccountId(),
        status,
        assignedTo);
  }

  /** 운영 업무가 바꾸는 표의 내용. */
  private String operationalState() {
    StringBuilder state = new StringBuilder();
    for (String table :
        List.of("accounts", "operators", "account_release_requests", "suspicious_transactions")) {
      state.append(
          jdbcTemplate.queryForObject(
              "select md5(coalesce(string_agg(t::text, '|' order by t::text), '')) from "
                  + table
                  + " t",
              String.class));
    }
    return state.toString();
  }

  // 등급을 바꾸는 화면은 아직 없어 이벤트를 직접 발행한다.
  @Test
  void 고객_등급_변경은_시스템으로_남긴다() {
    changeGrade();

    Entry entry = onlyNewEntry();
    assertThat(entry.eventType()).isEqualTo("CUSTOMER_GRADE_CHANGED");
    assertThat(entry.actorType()).isEqualTo("SYSTEM");
    assertThat(entry.targetId()).isEqualTo(customer.getCustomerId().toString());
  }

  @Test
  void 로그인은_성공과_실패와_잠금을_남긴다() throws Exception {
    String operatorLoginId = saveOperator(customer.getCustomerId());
    String id = customer.getCustomerId().toString();
    for (String[] target :
        List.of(
            new String[] {"/api/v1/auth/login", customer.getLoginId(), "CUSTOMER"},
            new String[] {"/api/v1/admin/auth/login", operatorLoginId, "OPERATOR"})) {
      assertThat(login(target[0], target[1], PASSWORD)).isEqualTo(200);
      Entry success = onlyNewEntry();
      assertThat(success.eventType()).isEqualTo("LOGIN_SUCCEEDED");
      assertThat(success.actorType()).isEqualTo(target[2]);
      assertThat(success.actorId()).isEqualTo(id);
      assertThat(success.requestId()).isNotBlank();

      for (int attempt = 0; attempt < 5; attempt++) {
        assertThat(login(target[0], target[1], "wrong-password-1234")).isEqualTo(401);
      }
      assertThat(login(target[0], target[1], PASSWORD)).isEqualTo(423);
      List<Entry> failures = newEntries();
      assertThat(failures)
          .extracting(Entry::eventType)
          .containsExactly(
              "LOGIN_FAILED", "LOGIN_FAILED", "LOGIN_FAILED", "LOGIN_FAILED", "LOGIN_LOCKED");
      assertThat(failures)
          .allSatisfy(
              entry -> {
                assertThat(entry.actorType()).isEqualTo("SYSTEM");
                assertThat(entry.targetType()).isEqualTo(target[2]);
                assertThat(entry.targetId()).isEqualTo(id);
              });
    }
  }

  @Test
  void 동시에_실패해도_다섯_건까지만_남기고_없는_아이디는_남기지_않는다() throws Exception {
    Race.run(
        Collections.nCopies(
            20, () -> login("/api/v1/auth/login", customer.getLoginId(), "wrong-password-1234")));
    assertThat(newEntries())
        .hasSize(5)
        .extracting(Entry::eventType)
        .containsOnlyOnce("LOGIN_LOCKED");

    assertThat(login("/api/v1/auth/login", "password-typed-here", PASSWORD)).isEqualTo(401);
    assertThat(login("/api/v1/admin/auth/login", "password-typed-here", PASSWORD)).isEqualTo(401);
    assertThat(newEntries()).isEmpty();
  }

  // 로그인이 커넥션을 쥔 채 감사 기록용 커넥션을 기다리면 풀 크기(10)만큼 몰렸을 때 모두 멈춘다.
  @Test
  void 커넥션_풀보다_많은_동시_로그인이_모두_끝난다() throws Exception {
    assertThat(
            Race.run(
                Collections.nCopies(
                    30, () -> login("/api/v1/auth/login", customer.getLoginId(), PASSWORD))))
        .containsOnly(200);
    assertThat(newEntries())
        .hasSize(30)
        .extracting(Entry::eventType)
        .containsOnly("LOGIN_SUCCEEDED");
  }

  @Test
  void 로그인은_기록하지_못해도_된다() throws Exception {
    rejectAuditInserts();

    assertThat(login("/api/v1/auth/login", customer.getLoginId(), PASSWORD)).isEqualTo(200);
    assertThat(login("/api/v1/auth/login", customer.getLoginId(), "wrong-password-1234"))
        .isEqualTo(401);
  }

  private int login(String path, String loginId, String password) throws Exception {
    return mockMvc
        .perform(
            post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("loginId", loginId, "password", password))))
        .andReturn()
        .getResponse()
        .getStatus();
  }

  private void changeGrade() {
    eventPublisher.publishEvent(
        new CustomerGradeChangedEvent(
            customer.getCustomerId(),
            "GENERAL",
            "EDD",
            "LOW",
            "HIGH",
            "SYSTEM",
            OffsetDateTime.now()));
  }

  private MockHttpServletRequestBuilder changeStatus(String target) throws Exception {
    return patch("/api/v1/accounts/" + account.getAccountId() + "/status")
        .contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("targetStatus", target, "reason", "이상거래 의심")));
  }

  private void assertSystem(Entry entry, String eventType) {
    assertThat(entry.eventType()).isEqualTo(eventType);
    assertThat(entry.actorType()).isEqualTo("SYSTEM");
    assertThat(entry.actorId()).isNull();
    assertThat(entry.requestId()).isNull();
  }

  private Long saveContract() {
    String code = "AUDIT-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)"
            + " values (?, '감사 기록 검증용', 0.0300, 1000, 12)",
        code);
    Long contractId =
        jdbcTemplate.queryForObject(
            "insert into product_contracts (customer_id, product_code, account_id, subscription_amount,"
                + " subscribed_at, maturity_at, status) values (?, ?, ?, 10000, now() - interval '1 year',"
                + " now(), 'ACTIVE') returning contract_id",
            Long.class,
            customer.getCustomerId(),
            code,
            account.getAccountId());
    // 가입 출금 거래가 없는 계약은 지급을 보류한다.
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('SUBSCRIPTION', ?, 10000, ?, 'COMPLETED')",
        account.getAccountId(),
        "SUBSCRIBE-" + contractId);
    return contractId;
  }

  private void payMaturity(Long contractId) {
    transactionTemplate.executeWithoutResult(
        status ->
            maturityWriter.write(
                Chunk.of(
                    maturityProcessor.process(
                        contractRepository.findById(contractId).orElseThrow()))));
  }

  /** DB가 감사 기록을 거절하게 만든다. 저장 코드를 바꿔치기하지 않아 실제 실패와 같은 경로를 지난다. */
  private void rejectAuditInserts() {
    jdbcTemplate.execute(
        "create or replace function reject_audit() returns trigger language plpgsql as"
            + " $$ begin raise exception '감사 기록 거절'; end $$");
    jdbcTemplate.execute(
        "create trigger reject_audit before insert on audit_log for each row execute function reject_audit()");
  }

  /** 거래 수, 원장 수, 두 계좌의 잔액과 묶인 금액. */
  private String money() {
    return jdbcTemplate.queryForObject(
        "select (select count(*) from transactions) || '/' || (select count(*) from ledger_entries)"
            + " || '/' || (select string_agg(current_balance_cache || ':' || hold_amount, ',' order by account_id)"
            + " from accounts where account_id in (?, ?))",
        String.class,
        account.getAccountId(),
        receiver.getAccountId());
  }

  private Entry onlyNewEntry() {
    List<Entry> entries = newEntries();
    assertThat(entries).hasSize(1);
    return entries.getFirst();
  }

  /** 마지막으로 확인한 뒤에 생긴 기록. */
  private List<Entry> newEntries() {
    long from = lastLogId;
    lastLogId =
        jdbcTemplate.queryForObject("select coalesce(max(log_id), 0) from audit_log", Long.class);
    return jdbcTemplate.query(
        "select * from audit_log where log_id > ? order by log_id",
        (rs, row) ->
            new Entry(
                rs.getString("event_type"),
                rs.getString("actor_type"),
                rs.getString("actor_id"),
                rs.getString("target_type"),
                rs.getString("target_id"),
                rs.getString("detail"),
                rs.getString("request_id")),
        from);
  }

  private MockHttpServletRequestBuilder cash(String path, String key) throws Exception {
    return post("/api/v1/accounts/" + account.getAccountId() + path)
        .contentType(MediaType.APPLICATION_JSON)
        .content(json(Map.of("amount", "1000", "channel", "ATM")))
        .header("Idempotency-Key", key);
  }

  private MockHttpServletRequestBuilder transfer() throws Exception {
    return post("/api/v1/transfers")
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            json(
                Map.of(
                    "fromAccountNumber", account.getAccountNumber(),
                    "toAccountNumber", receiver.getAccountNumber(),
                    "amount", "1000")))
        .header("Idempotency-Key", UUID.randomUUID().toString());
  }

  private MockHttpServletResponse send(MockHttpServletRequestBuilder request, int status)
      throws Exception {
    return sendAs(session, request, status);
  }

  private MockHttpServletResponse sendAs(
      Session session, MockHttpServletRequestBuilder request, int status) throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(withSession(request, session)).andReturn().getResponse();
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(status);
    return response;
  }

  private JsonNode data(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsString()).path("data");
  }
}
