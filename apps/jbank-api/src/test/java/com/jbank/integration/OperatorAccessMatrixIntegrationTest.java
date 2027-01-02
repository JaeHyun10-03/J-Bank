package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.KycGrade;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** 역할 × 경로 표(REQ-01). 서버에 등록된 경로를 직접 읽어 비교하므로, 새 운영자 경로를 표에 적지 않으면 실패한다. */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
class OperatorAccessMatrixIntegrationTest extends AbstractAdminIntegrationTest {

  // 표의 글자: V 조회, P 처리, A 관리자, D 체험, C 비밀번호를 바꿔야 하는 운영자
  private static final String EVERYONE = "VPADC";
  private static final String READ = "VPAD";
  private static final String PROCESS = "PA";
  private static final String MANAGE = "A";

  private static final Map<String, String> EXPECTED =
      new TreeMap<>(
          Map.ofEntries(
              Map.entry("GET /api/v1/admin/me", EVERYONE),
              Map.entry("POST /api/v1/admin/auth/logout", EVERYONE),
              Map.entry("POST /api/v1/admin/me/password", "VPAC"),
              Map.entry("GET /api/v1/admin/operators", MANAGE),
              Map.entry("POST /api/v1/admin/operators", MANAGE),
              Map.entry("PATCH /api/v1/admin/operators/{operatorId}/role", MANAGE),
              Map.entry("PATCH /api/v1/admin/operators/{operatorId}/status", MANAGE),
              Map.entry("POST /api/v1/admin/operators/{operatorId}/password-reset", MANAGE),
              Map.entry("POST /api/v1/admin/customers/search", READ),
              Map.entry("GET /api/v1/admin/customers/{customerId}", READ),
              Map.entry("GET /api/v1/admin/accounts/{accountId}", READ),
              Map.entry("GET /api/v1/admin/accounts/{accountId}/transactions", READ),
              Map.entry("GET /api/v1/admin/release-requests", READ),
              Map.entry("POST /api/v1/admin/accounts/{accountId}/release-requests", PROCESS),
              Map.entry("POST /api/v1/admin/release-requests/{releaseRequestId}/approve", PROCESS),
              Map.entry("POST /api/v1/admin/release-requests/{releaseRequestId}/reject", PROCESS),
              Map.entry("POST /api/v1/admin/release-requests/{releaseRequestId}/cancel", PROCESS),
              Map.entry("GET /api/v1/admin/summary", READ),
              Map.entry(
                  "POST /api/v1/admin/suspicious-transactions/{suspiciousTransactionId}/assign",
                  PROCESS),
              Map.entry(
                  "POST /api/v1/admin/suspicious-transactions/{suspiciousTransactionId}/conclude",
                  PROCESS),
              Map.entry("GET /api/v1/admin/audit-logs", READ),
              Map.entry("GET /api/v1/admin/batch/jobs", READ),
              // 체험 계정에는 로그를 열지 않는다.
              Map.entry("POST /api/v1/admin/server-logs/search", "VPA"),
              Map.entry("GET /api/v1/admin/ctr-reports", READ),
              Map.entry("GET /api/v1/admin/batch/executions", READ),
              Map.entry("GET /api/v1/admin/daily-closings", READ),
              Map.entry("GET /api/v1/admin/daily-closings/{closingId}", READ),
              Map.entry(
                  "GET /api/v1/admin/daily-closings/{closingId}/accounts/{account}/entries", READ),
              Map.entry("GET /api/v1/admin/reconciliations", READ),
              Map.entry("GET /api/v1/admin/reconciliations/{reconciliationId}", READ),
              Map.entry("GET /api/v1/admin/suspicious-transactions", READ),
              Map.entry("PATCH /api/v1/accounts/{accountId}/status", PROCESS)));

  /** 로그인하지 않고 쓰는 경로. */
  private static final Set<String> PUBLIC =
      Set.of("POST /api/v1/admin/auth/login", "POST /api/v1/admin/auth/demo-login");

  @Autowired private RequestMappingHandlerMapping requestMappingHandlerMapping;

  @Test
  void 등록된_운영자_경로가_모두_표에_있다() {
    Set<String> registered =
        requestMappingHandlerMapping.getHandlerMethods().keySet().stream()
            .flatMap(
                info ->
                    info.getPatternValues().stream()
                        .flatMap(
                            pattern ->
                                info.getMethodsCondition().getMethods().stream()
                                    .map(method -> method + " " + pattern)))
            .filter(
                route ->
                    route.contains(" /api/v1/admin")
                        || route.equals("PATCH /api/v1/accounts/{accountId}/status"))
            .filter(route -> !PUBLIC.contains(route))
            .collect(Collectors.toCollection(TreeSet::new));

    assertThat(registered).isEqualTo(EXPECTED.keySet());
  }

  @Test
  void 역할마다_표대로_허용하고_거절한_요청은_아무것도_바꾸지_않는다() throws Exception {
    // 고객 쿠키만 있는 요청과 섞이지 않게 먼저 만든다.
    Session customer = loginCustomer(saveCustomer(KycGrade.GENERAL));
    Map<Character, Session> sessions = new LinkedHashMap<>();
    sessions.put('V', operator(OperatorRole.VIEWER));
    sessions.put('P', operator(OperatorRole.PROCESSOR));
    sessions.put('A', operator(OperatorRole.ADMIN));
    resetDemoLimits();
    sessions.put('D', demo());
    sessions.put('C', operator(OperatorRole.ADMIN, true));

    Map<String, String> targets = targets(sessions.get('P').id(), sessions.get('V').id());

    for (Map.Entry<String, String> row : EXPECTED.entrySet()) {
      String route = row.getKey();
      if (route.endsWith("/auth/logout")) {
        continue; // 로그아웃하면 다음 칸을 볼 수 없어 아래에서 따로 본다.
      }
      String before = snapshot();
      assertThat(outcome(mockMvc.perform(effective(route, targets)).andReturn().getResponse()))
          .as(route + " 미인증")
          .isEqualTo("401 COMMON_002_UNAUTHORIZED");
      assertThat(
              outcome(
                  mockMvc
                      .perform(effective(route, targets).cookie(customer.token(), customer.csrf()))
                      .andReturn()
                      .getResponse()))
          .as(route + " 고객")
          .isEqualTo("403 COMMON_003_FORBIDDEN");
      for (Map.Entry<Character, Session> session : sessions.entrySet()) {
        char role = session.getKey();
        boolean allowed = row.getValue().indexOf(role) >= 0;
        if (!allowed) {
          // CSRF 값이 없어도 역할을 먼저 판정한다.
          Cookie token = session.getValue().token();
          for (MockHttpServletRequestBuilder denied :
              List.of(
                  effective(route, targets).cookie(token),
                  withSession(effective(route, targets), session.getValue()))) {
            assertThat(outcome(mockMvc.perform(denied).andReturn().getResponse()))
                .as(route + " " + role)
                .isEqualTo(
                    role == 'C'
                        ? "403 AUTH_007_PASSWORD_CHANGE_REQUIRED"
                        : "403 COMMON_003_FORBIDDEN");
          }
        }
      }
      assertThat(snapshot()).as(route).isEqualTo(before);

      for (Map.Entry<Character, Session> session : sessions.entrySet()) {
        if (row.getValue().indexOf(session.getKey()) >= 0) {
          // 없는 번호와 빈 본문이라 400·404일 수 있다. 권한에서 막히지 않는 것만 본다.
          assertThat(call(session.getValue(), request(route)).getStatus())
              .as(route + " " + session.getKey())
              .isNotIn(401, 403);
          if (!route.startsWith("GET")) {
            assertThat(
                    outcome(
                        mockMvc
                            .perform(request(route).cookie(session.getValue().token()))
                            .andReturn()
                            .getResponse()))
                .as(route + " " + session.getKey() + " 위조 방지 토큰 없음")
                .isEqualTo("403 COMMON_007_CSRF_TOKEN_INVALID");
          }
        }
      }
    }

    for (Session session : sessions.values()) {
      assertThat(outcome(session, request("POST /api/v1/admin/auth/logout"))).isEqualTo("204");
      // 체험 계정은 여러 방문자가 함께 써서 한 사람이 나가도 토큰을 폐기하지 않는다.
      assertThat(outcome(session, request("GET /api/v1/admin/me")))
          .isEqualTo(session == sessions.get('D') ? "200" : "401 COMMON_002_UNAUTHORIZED");
    }
  }

  @Test
  void 표에_없는_경로는_관리자에게도_열지_않는다() throws Exception {
    Session admin = operator(OperatorRole.ADMIN);
    for (String route :
        List.of(
            "GET /api/v1/admin/unknown",
            "DELETE /api/v1/admin/audit-logs",
            "POST /api/v1/admin/me")) {
      assertThat(outcome(admin, request(route))).as(route).isEqualTo("403 COMMON_003_FORBIDDEN");
    }
  }

  @Test
  void 역할_변경과_사용_중지는_이미_준_토큰의_다음_요청부터_적용된다() throws Exception {
    Session operator = operator(OperatorRole.PROCESSOR);
    String suspend = "PATCH /api/v1/accounts/{accountId}/status";
    assertThat(call(operator, request(suspend)).getStatus()).isNotIn(401, 403);

    jdbcTemplate.update(
        "update operators set role = 'VIEWER' where operator_id = ?", operator.id());
    assertThat(outcome(operator, request(suspend))).isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(ok(operator, request("GET /api/v1/admin/me")).path("role").asText())
        .isEqualTo("VIEWER");

    jdbcTemplate.update(
        "update operators set status = 'DISABLED' where operator_id = ?", operator.id());
    assertThat(outcome(operator, request("GET /api/v1/admin/me")))
        .isEqualTo("401 COMMON_002_UNAUTHORIZED");
  }

  private static MockHttpServletRequestBuilder request(String route) {
    String[] parts = route.split(" ");
    String path = parts[1].replace("{account}", "CASH").replaceAll("\\{[^}]+}", "0");
    return MockMvcRequestBuilders.request(HttpMethod.valueOf(parts[0]), path)
        .contentType(MediaType.APPLICATION_JSON)
        .content("{}");
  }

  /** 경로마다 실제로 처리할 수 있는 상태의 행. 권한 확인이 빠지면 그 행이 바뀌어 드러난다. */
  private Map<String, String> targets(Long requesterId, Long operatorId) {
    Long idle = suspendedAccount();
    Long waiting = suspendedAccount();
    Long requestId =
        jdbcTemplate.queryForObject(
            "insert into account_release_requests (account_id, status, reason, requested_by, requested_at)"
                + " values (?, 'PENDING', '확인', ?, now()) returning release_request_id",
            Long.class,
            waiting,
            requesterId);
    Long transactionId =
        jdbcTemplate.queryForObject(
            "insert into transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status)"
                + " values ('TRANSFER', ?, ?, 1, ?, 'COMPLETED') returning transaction_id",
            Long.class,
            idle,
            waiting,
            UUID.randomUUID().toString());
    Long suspiciousId =
        jdbcTemplate.queryForObject(
            "insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at)"
                + " values (?, ?, 'RAPID_REPEATED_TRANSFER', 1, '확인', now()) returning suspicious_transaction_id",
            Long.class,
            transactionId,
            idle);
    return Map.of(
        "{accountId}",
        idle.toString(),
        "{releaseRequestId}",
        requestId.toString(),
        "{suspiciousTransactionId}",
        suspiciousId.toString(),
        "{operatorId}",
        operatorId.toString(),
        "{customerId}",
        "0",
        "{closingId}",
        "0",
        "{account}",
        "CASH",
        "{reconciliationId}",
        "0");
  }

  private Long suspendedAccount() {
    Long accountId =
        saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0").getAccountId();
    jdbcTemplate.update("update accounts set status = 'SUSPENDED' where account_id = ?", accountId);
    return accountId;
  }

  /** 권한만 있으면 성공할 요청. 모든 경로의 필드를 한 본문에 담고, 각 경로는 자기 필드만 읽는다. */
  private static MockHttpServletRequestBuilder effective(
      String route, Map<String, String> targets) {
    String[] parts = route.split(" ");
    String path = parts[1];
    for (Map.Entry<String, String> target : targets.entrySet()) {
      path = path.replace(target.getKey(), target.getValue());
    }
    return MockMvcRequestBuilders.request(HttpMethod.valueOf(parts[0]), path)
        .contentType(MediaType.APPLICATION_JSON)
        .content(
            """
            {"targetStatus":"DORMANT","reason":"확인","status":"DISABLED","role":"PROCESSOR",
             "loginId":"matrix-new","temporaryPassword":"temporary-pass-1","result":"CLEARED","memo":"확인"}
            """);
  }

  @Test
  void 거절을_확인할_때_쓰는_요청은_권한이_있으면_실제로_바꾼다() throws Exception {
    Session admin = operator(OperatorRole.ADMIN);
    Long processor = operator(OperatorRole.PROCESSOR).id();
    for (String route : EXPECTED.keySet()) {
      // 내 비밀번호와 로그아웃은 대상이 본인이라 따로 시험한다. 취소는 요청한 본인만, 결론은 맡은 뒤에만 된다.
      if (route.startsWith("GET")
          || route.contains("/admin/me/")
          || route.contains("/auth/")
          || route.endsWith("/cancel")
          || route.endsWith("/conclude")
          || route.endsWith("/search")) {
        continue;
      }
      Map<String, String> targets = targets(processor, operator(OperatorRole.VIEWER).id());
      String before = snapshot();
      assertThat(call(admin, effective(route, targets)).getStatus()).as(route).isLessThan(300);
      assertThat(snapshot()).as(route).isNotEqualTo(before);
    }
  }

  /** 운영자 요청이 바꿀 수 있는 모든 표의 내용 해시. */
  private String snapshot() {
    return List.of(
            "accounts",
            "account_release_requests",
            "audit_log",
            "operators",
            "suspicious_transactions")
        .stream()
        .map(
            table ->
                jdbcTemplate.queryForObject(
                    "select count(*) || ':' || coalesce(md5(string_agg(t::text, '|' order by t::text)), '') from "
                        + table
                        + " t",
                    String.class))
        .collect(Collectors.joining(","));
  }
}
