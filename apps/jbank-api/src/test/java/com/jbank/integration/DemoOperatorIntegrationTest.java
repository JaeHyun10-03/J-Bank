package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.common.masking.PersonalDataMask;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.Race;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 체험 로그인과 가림(REQ-05·06). */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
class DemoOperatorIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String ADMIN = "/api/v1/admin";

  @BeforeEach
  void reset() {
    resetDemoLimits();
  }

  @Test
  void 처음_동시에_들어와도_계정은_하나이고_한_명이_나가도_다른_방문자는_남는다() throws Exception {
    List<Session> sessions =
        Race.run(List.<Callable<Session>>of(this::demo, this::demo, this::demo));
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from operators where role = 'DEMO'", Integer.class))
        .isEqualTo(1);

    assertThat(outcome(sessions.get(0), post(ADMIN + "/auth/logout"))).isEqualTo("204");
    JsonNode me = ok(sessions.get(1), get(ADMIN + "/me"));
    assertThat(me.path("role").asText()).isEqualTo("DEMO");
    assertThat(me.path("loginId").asText()).isEqualTo("de***");
  }

  @Test
  void 체험_계정은_비밀번호로_들어올_수_없고_기록도_남기지_않는다() throws Exception {
    String loginId =
        jdbcTemplate.queryForObject(
            "select login_id from operators where operator_id = ?", String.class, demoOperatorId());
    long before = auditCount();
    for (String password : List.of("!", "", " ", "demo", PASSWORD)) {
      var response =
          mockMvc
              .perform(
                  post(ADMIN + "/auth/login")
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(json(Map.of("loginId", loginId, "password", password))))
              .andReturn()
              .getResponse();
      assertThat(response.getStatus()).as(password).isIn(400, 401);
    }
    Session demo = demo();
    ok(demo, body(post(ADMIN + "/customers/search"), Map.of()));
    ok(demo, get(ADMIN + "/suspicious-transactions"));
    assertThat(auditCount()).isEqualTo(before);
  }

  @Test
  void 가리는_형식은_짧은_값에서도_전부를_드러내지_않는다() {
    assertThat(PersonalDataMask.name("김민수")).isEqualTo("김**");
    assertThat(PersonalDataMask.name("김민")).isEqualTo("김**");
    assertThat(PersonalDataMask.name("김")).isEqualTo("**");
    assertThat(PersonalDataMask.name("𠮷")).isEqualTo("**");
    assertThat(PersonalDataMask.loginId("abcd")).isEqualTo("ab***");
    assertThat(PersonalDataMask.loginId("abc")).isEqualTo("***");
    assertThat(PersonalDataMask.number("010-1234-5678")).isEqualTo("***5678");
    assertThat(PersonalDataMask.number("5678")).isEqualTo("***");
    assertThat(PersonalDataMask.name(null)).isNull();
  }

  /** 모든 조회 경로를 실제 자료로 불러 필드 이름과 값을 확인한다. 원문은 다른 문자열과 겹치지 않는 값으로 만든다. */
  @Test
  void 모든_조회에서_허용한_필드만_가린_형식으로_준다() throws Exception {
    Fixture fixture = new Fixture();
    Session demo = demo();

    JsonNode customers = ok(demo, body(post(ADMIN + "/customers/search"), Map.of()));
    JsonNode customerRow = find(customers, "customerId", fixture.customerId());
    assertFields(customerRow, "customerId", "name", "loginId", "status", "kycGrade", "createdAt");
    assertThat(customerRow.path("name").asText()).isEqualTo("원**");
    assertThat(customerRow.path("loginId").asText()).isEqualTo("us***");

    JsonNode customer = ok(demo, get(ADMIN + "/customers/" + fixture.customerId()));
    assertFields(
        customer,
        "customerId",
        "name",
        "loginId",
        "status",
        "birthDate",
        "phone",
        "kycGrade",
        "amlRiskLevel",
        "createdAt",
        "gradeHistory",
        "accounts");
    assertThat(customer.path("birthDate").asText()).isEqualTo("1990");
    assertThat(customer.path("phone").asText()).isEqualTo("***5678");
    assertFields(customer.at("/gradeHistory/0"), "kycGrade", "amlRiskLevel", "assessedAt");
    assertFields(
        customer.at("/accounts/0"),
        "accountId",
        "accountNumber",
        "accountType",
        "status",
        "balance",
        "openedAt");

    JsonNode account = ok(demo, get(ADMIN + "/accounts/" + fixture.accountId()));
    assertFields(
        account,
        "accountId",
        "accountNumber",
        "accountType",
        "status",
        "balance",
        "holdAmount",
        "availableBalance",
        "openedAt",
        "customerId",
        "customerName",
        "latestReleaseRequest");
    assertThat(account.path("accountNumber").asText()).matches("\\*\\*\\*.{4}");
    assertReleaseRequest(account.path("latestReleaseRequest"));

    JsonNode transactions =
        ok(demo, get(ADMIN + "/accounts/" + fixture.accountId() + "/transactions"));
    assertFields(
        transactions.at("/content/0"),
        "transactionId",
        "type",
        "status",
        "direction",
        "amount",
        "counterpartyAccountId",
        "counterpartyAccountNumber",
        "counterpartyName",
        "createdAt");

    JsonNode releases = ok(demo, get(ADMIN + "/release-requests"));
    assertReleaseRequest(find(releases, "accountId", fixture.accountId()));

    JsonNode suspicious = ok(demo, get(ADMIN + "/suspicious-transactions").param("size", "100"));
    JsonNode suspiciousRow = find(suspicious, "accountId", fixture.accountId());
    assertFields(
        suspiciousRow,
        "suspiciousTransactionId",
        "transactionId",
        "accountId",
        "accountNumber",
        "ruleType",
        "amount",
        "detail",
        "detectedAt",
        "status",
        "assignedTo",
        "assignedToLoginId",
        "assignedAt",
        "concludedBy",
        "concludedByLoginId",
        "concludedAt");

    JsonNode audits = ok(demo, get(ADMIN + "/audit-logs").param("size", "100"));
    JsonNode audit = find(audits, "targetId", fixture.accountId());
    assertFields(
        audit,
        "logId",
        "eventType",
        "actorType",
        "actorId",
        "targetType",
        "targetId",
        "occurredAt");

    JsonNode summary = ok(demo, get(ADMIN + "/summary"));
    assertFields(
        summary,
        "openSuspiciousTransactions",
        "pendingReleaseRequests",
        "suspendedAccounts",
        "failedBatchJobs",
        "reconciliation",
        "dailyClosing");

    String everything =
        List.of(customers, customer, account, transactions, releases, suspicious, audits, summary)
            .toString();
    for (String secret : fixture.secrets()) {
      assertThat(everything).doesNotContain(secret);
    }
  }

  @Test
  void 값을_맞혀_확인하는_검색은_403이다() throws Exception {
    Session demo = demo();
    for (MockHttpServletRequestBuilder request :
        List.of(
            body(post(ADMIN + "/customers/search"), Map.of("searchType", "NAME", "keyword", "원문")),
            body(
                post(ADMIN + "/customers/search"),
                Map.of("searchType", "CUSTOMER_ID", "keyword", "1")),
            get(ADMIN + "/audit-logs").param("actorId", "1"),
            get(ADMIN + "/audit-logs").param("targetId", "1"))) {
      assertThat(outcome(demo, request)).isEqualTo("403 COMMON_003_FORBIDDEN");
    }
    ok(demo, get(ADMIN + "/audit-logs").param("eventType", "LOGIN_FAILED"));
  }

  @Test
  void 체험_로그인은_1분에_60회까지다() throws Exception {
    List<String> results = new ArrayList<>();
    for (int i = 0; i < 61; i++) {
      results.add(
          outcome(mockMvc.perform(post(ADMIN + "/auth/demo-login")).andReturn().getResponse()));
    }
    assertThat(results.subList(0, 60)).containsOnly("200");
    assertThat(results.get(60)).isEqualTo("429 COMMON_010_TOO_MANY_REQUESTS");
  }

  @Test
  void 체험_조회는_합쳐서_1분에_300회이고_일반_운영자와_로그아웃은_막지_않는다() throws Exception {
    Session operator = operator(OperatorRole.VIEWER);
    Session first = demo();
    Session second = demo();
    for (int i = 0; i < 300; i++) {
      Session session = i % 2 == 0 ? first : second;
      assertThat(call(session, get(ADMIN + "/me")).getStatus()).isEqualTo(200);
    }
    assertThat(outcome(first, get(ADMIN + "/summary")))
        .isEqualTo("429 COMMON_010_TOO_MANY_REQUESTS");
    assertThat(outcome(operator, get(ADMIN + "/summary"))).isEqualTo("200");
    assertThat(outcome(first, post(ADMIN + "/auth/logout"))).isEqualTo("204");
  }

  private static void assertReleaseRequest(JsonNode request) {
    assertFields(
        request,
        "releaseRequestId",
        "status",
        "requestedBy",
        "requestedByLoginId",
        "requestedAt",
        "decidedBy",
        "decidedByLoginId",
        "decidedAt",
        "accountId",
        "accountNumber",
        "accountStatus",
        "customerId",
        "customerName");
    assertThat(request.path("requestedByLoginId").asText()).isEqualTo("op***");
  }

  /** 값이 있는 필드가 정확히 이것들이다. null은 주지 않은 것으로 본다. */
  private static void assertFields(JsonNode node, String... expected) {
    Set<String> present = new TreeSet<>();
    node.fields()
        .forEachRemaining(
            field -> {
              if (!field.getValue().isNull()) {
                present.add(field.getKey());
              }
            });
    assertThat(present).containsExactlyInAnyOrder(expected);
  }

  private static JsonNode find(JsonNode page, String field, String value) {
    for (JsonNode row : page.path("content")) {
      if (value.equals(row.path(field).asText())) {
        return row;
      }
    }
    throw new AssertionError(field + "=" + value + " 행이 없습니다: " + page);
  }

  private long auditCount() {
    return jdbcTemplate.queryForObject("select count(*) from audit_log", Long.class);
  }

  /** 모든 항목이 채워진 고객 한 명과 그 계좌·거래·요청·이상거래. */
  private final class Fixture {

    private final Customer customer = saveCustomer(KycGrade.EDD);
    private final Account account = saveAccount(customer.getCustomerId(), "1000");
    private final String operatorLoginId;
    private final String reason = "사유-" + UUID.randomUUID();
    private final String requestId = UUID.randomUUID().toString();

    Fixture() throws Exception {
      Session requester = operator(OperatorRole.PROCESSOR);
      Session decider = operator(OperatorRole.PROCESSOR);
      operatorLoginId =
          jdbcTemplate.queryForObject(
              "select login_id from operators where operator_id = ?", String.class, requester.id());
      jdbcTemplate.update(
          "update customers set name = '원문이름' where customer_id = ?", customer.getCustomerId());
      jdbcTemplate.update(
          "insert into customer_risk_assessment_history (customer_id, kyc_grade, aml_risk_level,"
              + " transaction_purpose, fund_source, assessed_by, assessed_at)"
              + " values (?, 'EDD', 'HIGH', ?, ?, 'SYSTEM', now())",
          customer.getCustomerId(),
          reason,
          reason);
      Long transactionId =
          jdbcTemplate.queryForObject(
              "insert into transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, memo)"
                  + " values ('TRANSFER', ?, ?, 100, ?, 'COMPLETED', ?) returning transaction_id",
              Long.class,
              account.getAccountId(),
              account.getAccountId(),
              UUID.randomUUID().toString(),
              reason);
      jdbcTemplate.update(
          "insert into account_release_requests (account_id, status, reason, requested_by, requested_at,"
              + " decided_by, decided_at, decision_reason) values (?, 'REJECTED', ?, ?, now(), ?, now(), ?)",
          account.getAccountId(),
          reason,
          requester.id(),
          decider.id(),
          reason);
      jdbcTemplate.update(
          "insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at,"
              + " case_status, assigned_to, assigned_at, concluded_by, concluded_at, conclusion_memo)"
              + " values (?, ?, 'SINGLE_TRANSACTION_THRESHOLD_EXCEEDED', 100, '단일 임계금액 초과', now() + interval '1 hour',"
              + " 'CONFIRMED', ?, now(), ?, now(), ?)",
          transactionId,
          account.getAccountId(),
          requester.id(),
          requester.id(),
          reason);
      jdbcTemplate.update(
          "insert into audit_log (event_type, actor_type, actor_id, target_type, target_id, detail, occurred_at, request_id)"
              + " values ('ACCOUNT_STATUS_CHANGED', 'OPERATOR', ?, 'ACCOUNT', ?, jsonb_build_object('reason', ?::text), now(), ?)",
          requester.id().toString(),
          accountId(),
          reason,
          requestId);
    }

    String customerId() {
      return customer.getCustomerId().toString();
    }

    String accountId() {
      return account.getAccountId().toString();
    }

    List<String> secrets() {
      return List.of(
          "원문이름",
          customer.getLoginId(),
          "010-1234-5678",
          "1990-01-01",
          "서울특별시",
          "회사원",
          "가입 때 적은",
          "900101",
          account.getAccountNumber(),
          operatorLoginId,
          reason,
          requestId);
    }
  }
}
