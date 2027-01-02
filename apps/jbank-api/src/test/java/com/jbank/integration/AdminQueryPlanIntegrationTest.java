package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.global.paging.Cursor;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.output.OutputFrame;

/**
 * 자료가 많을 때 운영자 목록이 표 전체를 훑지 않는지 확인한다(완료 기준 2).
 *
 * <p>SQL을 옮겨 적지 않고 실제 API를 부른 뒤, PostgreSQL이 그 쿼리를 실행한 계획(auto_explain)을 읽는다. 쿼리가 바뀌면 시험도 바뀐 쿼리를
 * 본다. 다른 시험에 많은 자료가 섞이지 않게 데이터베이스를 따로 쓴다.
 */
class AdminQueryPlanIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String DATABASE = "admin_plans";
  private static final int CUSTOMERS = 100_000;

  /** 표마다 이 줄 수까지만 읽으면 전체를 훑지 않은 것으로 본다. 자료의 10%다. */
  private static final Map<String, Long> LIMITS =
      Map.of(
          "customers", 10_000L,
          "accounts", 10_000L,
          "transactions", 10_000L,
          "audit_log", 30_000L,
          "suspicious_transactions", 5_000L,
          "ctr_report_queue", 10_000L);

  /** 한 표를 되풀이해 찾는 횟수의 상한. 하루치 원장의 줄 수다. 찾은 줄만 세면, 원장 줄마다 찾았지만 맞는 줄이 적은 계획을 놓친다. */
  private static final long MAX_LOOPS = 10_000;

  private static final Map<String, Long> LEDGER_LIMITS =
      Map.of(
          "transactions", 10_000L,
          "ledger_entries", 100_000L,
          "gl_entries", 50_000L,
          "pending_credits", 50_000L);

  /** 부모가 정한 spring.datasource.url보다 나중에 적용되는 커넥션 풀 설정으로 접속 주소만 바꾼다. */
  @DynamicPropertySource
  static void useSeparateDatabase(DynamicPropertyRegistry registry) {
    psql(POSTGRES.getDatabaseName(), "create database " + DATABASE);
    for (String setting :
        List.of(
            "session_preload_libraries = 'auto_explain'",
            "auto_explain.log_min_duration = 0",
            "auto_explain.log_analyze = on",
            "auto_explain.log_format = 'json'")) {
      psql(DATABASE, "alter database " + DATABASE + " set " + setting);
    }
    registry.add(
        "spring.datasource.hikari.jdbc-url",
        () -> POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + DATABASE));
  }

  @Test
  void 목록과_요약은_자료의_10퍼센트까지만_읽는다() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Account quiet = saveAccount(customer.getCustomerId(), "0");
    fill(quiet.getAccountId());
    Session operator = operator(OperatorRole.VIEWER);
    String busyAccount =
        jdbcTemplate.queryForObject(
            "select account_id::text from accounts where account_number = 'A1'", String.class);
    OffsetDateTime middle = OffsetDateTime.now().minusDays(180);

    Map<String, MockHttpServletRequestBuilder> requests = new LinkedHashMap<>();
    requests.put("고객 최근 가입순", search(null, null));
    requests.put("고객번호 검색", search("CUSTOMER_ID", customer.getCustomerId().toString()));
    requests.put("로그인ID 검색", search("LOGIN_ID", customer.getLoginId()));
    requests.put("계좌번호 검색", search("ACCOUNT_NUMBER", quiet.getAccountNumber()));
    requests.put("이름 검색(1%)", search("NAME", "김42"));
    requests.put("이름 검색(10%)", search("NAME", "박2"));
    requests.put("이름 검색(없는 이름)", search("NAME", "없는이름"));
    requests.put("고객 상세", get("/api/v1/admin/customers/" + customer.getCustomerId()));
    requests.put(
        "거래가 적은 계좌", get("/api/v1/admin/accounts/" + quiet.getAccountId() + "/transactions"));
    requests.put("거래가 많은 계좌", get("/api/v1/admin/accounts/" + busyAccount + "/transactions"));
    requests.put("감사로그 기본 7일", audit());
    requests.put("감사로그 7일 중 드문 종류", audit().param("eventType", "NEVER_HAPPENED"));
    requests.put("감사로그 행위자 92일", audit().param("actorId", "77").param("from", daysAgo(92)));
    requests.put("감사로그 대상 92일", audit().param("targetId", "4242").param("from", daysAgo(92)));
    requests.put("감사로그 요청 번호", audit().param("requestId", "request-299000"));
    requests.put(
        "감사로그 중간부터 이어 받기",
        audit()
            .param("from", daysAgo(200))
            .param("to", daysAgo(170))
            .param("cursor", new Cursor(middle, 150_000L).encode()));
    requests.put("이상거래 전체", suspicious());
    requests.put("이상거래 미확인", suspicious().param("status", "OPEN"));
    requests.put("이상거래 규칙", suspicious().param("ruleType", "RAPID_REPEATED_TRANSFER"));
    requests.put(
        "이상거래 중간부터 이어 받기", suspicious().param("cursor", new Cursor(middle, 25_000L).encode()));
    requests.put("고액현금거래 전체", get("/api/v1/admin/ctr-reports"));
    requests.put(
        "고액현금거래 기간",
        get("/api/v1/admin/ctr-reports").param("from", "2026-06-01").param("to", "2026-06-30"));
    requests.put("해제 요청", get("/api/v1/admin/release-requests").param("status", "PENDING"));
    requests.put("요약", get("/api/v1/admin/summary"));

    assertWithinLimits(operator, requests, LIMITS);
  }

  /** 원장 100만 줄에서 가운데 날과 마지막 날의 계정별 내역. */
  @Test
  void 일계표의_계정_내역은_원장_전체를_읽지_않는다() throws Exception {
    Account account = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0");
    fillLedger(account.getAccountId());
    Session operator = operator(OperatorRole.VIEWER);
    Map<String, MockHttpServletRequestBuilder> requests = new LinkedHashMap<>();
    String lastClosing = null;
    for (String day : List.of("2026-06-20", "2026-08-08")) {
      String closing =
          "/api/v1/admin/daily-closings/"
              + jdbcTemplate.queryForObject(
                  "select closing_id from daily_closings where closing_type = 'DAILY' and closing_date = ?::date",
                  Long.class,
                  day);
      lastClosing = closing;
      requests.put("일계표 " + day, get(closing));
      for (String code : List.of("CASH", "DEMAND_DEPOSIT", "TRANSFER_CLEARING")) {
        String path = closing + "/accounts/" + code + "/entries";
        requests.put(code + " " + day, get(path));
        requests.put(
            code + " 이어 받기 " + day,
            get(path)
                .param(
                    "cursor",
                    new Cursor(OffsetDateTime.parse(day + "T12:00:00+09:00"), 1L).encode()));
      }
    }
    requests.put("마감 목록", get("/api/v1/admin/daily-closings"));
    // 같은 문장을 되풀이하면 PostgreSQL이 계정을 모르는 채로 만든 공통 계획으로 바꿀 수 있다. 여러 쪽을 넘겨 볼 때 생긴다.
    for (int i = 1; i <= 15; i++) {
      for (String code : List.of("CASH", "DEMAND_DEPOSIT", "TRANSFER_CLEARING")) {
        requests.put(
            code + " 되풀이 " + i,
            get(lastClosing + "/accounts/" + code + "/entries")
                .param(
                    "cursor",
                    new Cursor(OffsetDateTime.parse("2026-08-08T12:00:00+09:00"), 1L).encode()));
      }
    }

    assertWithinLimits(operator, requests, LEDGER_LIMITS);
    assertThat(ok(operator, requests.get("CASH 2026-06-20")).path("content")).hasSize(20);
  }

  /** 100일 동안 입금과 이체가 반씩 쌓인 장부. 하루 1만 줄이고, 이체는 보낸 쪽의 차변만 있다. */
  private void fillLedger(Long accountId) {
    psql(
        DATABASE,
        """
        -- 외래 키를 100만 번 확인하지 않는다.
        set session_replication_role = replica;
        create temp table rows as
        select 10000000 + n as id,
            timestamptz '2026-05-01T00:00:00+09:00' + (n - 1) * interval '8.64 seconds' as at
        from generate_series(1, 1000000) n;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id, amount,
            idempotency_key, status, processed_at, created_at)
        select id, case id %% 2 when 0 then 'DEPOSIT' else 'TRANSFER' end, case id %% 2 when 1 then %1$d end, %1$d,
            1, 'L' || id, 'COMPLETED', at, at from rows;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot,
            occurred_at, created_at)
        select %1$d, id, case id %% 2 when 0 then 'CREDIT' else 'DEBIT' end, 1, 0, at, at from rows order by id;
        insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
        select id, 'CASH', 'DEBIT', 1, at from rows where id %% 2 = 0 order by id;
        insert into pending_credits (transaction_id, account_id, amount, created_at)
        select id, %1$d, 1, at from rows where id %% 2 = 1 order by id;
        insert into daily_closings (closing_type, closing_date, status, period_start, period_end, snapshot, finished_at)
        select 'DAILY', day, 'CLOSED', day::timestamp at time zone 'Asia/Seoul',
            (day + 1)::timestamp at time zone 'Asia/Seoul', '9000000000:9000000000:', now()
        from (values (date '2026-06-20'), (date '2026-08-08')) v(day);
        -- 늦게 들어온 기록은 앞날의 것이다.
        insert into daily_closing_late_entries
        select c.closing_id, 'CUSTOMER', le.entry_id, le.transaction_id, le.occurred_at
        from daily_closings c, (select * from ledger_entries order by entry_id limit 30) le
        where c.closing_date = date '2026-08-08';
        set session_replication_role = origin;
        vacuum analyze;
        """
            .formatted(accountId));
  }

  private void assertWithinLimits(
      Session operator,
      Map<String, MockHttpServletRequestBuilder> requests,
      Map<String, Long> limits)
      throws Exception {
    List<String> exceeded = new ArrayList<>();
    for (var request : requests.entrySet()) {
      int start = logs().length();
      assertThat(outcome(operator, request.getValue())).as(request.getKey()).isEqualTo("200");
      for (JsonNode plan : plansAfter(start)) {
        for (Scan scan : scans(plan.path("Plan"))) {
          Long limit = limits.get(scan.table());
          if (limit == null) {
            continue;
          }
          // 증거 로그에 남긴다.
          System.out.printf(
              "PLAN | %s | %s | %s | %d | %d |%n",
              request.getKey(), scan.table(), scan.method(), scan.rows(), scan.loops());
          if (scan.rows() > limit
              || scan.loops() > MAX_LOOPS
              || scan.method().startsWith("Seq Scan")) {
            exceeded.add(request.getKey() + ": " + scan);
          }
        }
      }
    }
    assertThat(exceeded).isEmpty();
  }

  /** 고객 10만 명, 거래 10만 건, 감사로그 30만 건(1년), 이상거래 5만 건(1년), 고액현금거래 10만 건(1년). */
  private void fill(Long quietAccountId) {
    psql(
        DATABASE,
        """
        insert into customers (customer_id, name, login_id, password_hash, resident_reg_no_encrypted,
            resident_reg_no_hash, birth_date, phone_encrypted, identity_verification_method,
            identity_verified_at, kyc_grade, aml_risk_level, status, created_at, updated_at)
        select 10000 + n, (array['김','이','박','최'])[1 + n %% 4] || (n / 4 %% 100), 'u' || n, 'x', 'x', 'h' || n,
            '1990-01-01', 'x', 'FACE_TO_FACE', now(), 'GENERAL', 'LOW', 'ACTIVE', now(), now()
        from generate_series(1, %1$d) n;
        insert into accounts (account_id, account_number, customer_id, account_type, status,
            current_balance_cache, hold_amount, opened_at, created_at, updated_at)
        select 10000 + n, 'A' || n, 10000 + n, 'CHECKING', case when n %% 20 = 0 then 'SUSPENDED' else 'ACTIVE' end,
            0, 0, now(), now(), now()
        from generate_series(1, %1$d) n;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id,
            amount, idempotency_key, status, processed_at, created_at)
        select 10 + n, 'TRANSFER', case when n %% 20 = 0 then 10001 else 10001 + n %% 1000 end, 10002 + n %% 5000,
            1, 'k' || n, 'COMPLETED', now(), now()
        from generate_series(1, 100000) n;
        -- 조용한 계좌에는 아주 오래된 거래 한 건뿐이다. 최신 거래부터 훑으면 끝까지 읽게 된다.
        insert into transactions (transaction_id, transaction_type, to_account_id, amount, idempotency_key, status)
        values (1, 'DEPOSIT', %2$d, 1, 'quiet', 'COMPLETED');
        insert into audit_log (event_type, actor_type, actor_id, target_type, target_id, detail, occurred_at, request_id)
        select (array['TRANSFER_COMPLETED','DEPOSIT_COMPLETED','LOGIN_SUCCEEDED'])[1 + n %% 3], 'CUSTOMER',
            (n %% 1000)::text, 'TRANSACTION', (n %% 10000)::text, '{}',
            now() - (300000 - n) * interval '365 days' / 300000, 'request-' || n
        from generate_series(1, 300000) n;
        insert into operators (operator_id, login_id, password_hash, status) values (9999, 'owner', '!', 'ACTIVE');
        insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at,
            case_status, assigned_to, concluded_by, concluded_at, conclusion_memo)
        select 10 + n, 10001, case when n %% 10 = 0 then 'RAPID_REPEATED_TRANSFER' else 'LATE_NIGHT_HIGH_VALUE_TRANSFER' end,
            1, '탐지', now() - (50000 - n) * interval '365 days' / 50000,
            case when n %% 20 = 0 then 'OPEN' else 'CLEARED' end,
            case when n %% 20 = 0 then null else 9999 end, case when n %% 20 = 0 then null else 9999 end,
            case when n %% 20 = 0 then null else now() end, case when n %% 20 = 0 then null else '정상' end
        from generate_series(1, 50000) n;
        insert into account_release_requests (account_id, status, reason, requested_by, requested_at)
        select account_id, 'PENDING', '확인', 9999, now() from accounts where status = 'SUSPENDED';
        insert into ctr_report_queue (customer_id, account_id, transaction_date, total_cash_amount, status, created_at)
        select 10000 + n, 10000 + n, date '2026-12-31' - n %% 365, 12000000, 'LOGGED', now()
        from generate_series(1, 100000) n;
        vacuum analyze;
        """
            .formatted(CUSTOMERS, quietAccountId));
  }

  /**
   * @param rows 읽은 줄 수. 조건에 맞지 않아 버린 줄도 센다.
   * @param loops 이 표를 찾은 횟수. 찾은 줄이 없어도 횟수만큼 비용이 든다.
   */
  private record Scan(String table, String method, long rows, long loops) {}

  private static List<Scan> scans(JsonNode node) {
    List<Scan> scans = new ArrayList<>();
    if (node.has("Relation Name")) {
      long perLoop =
          node.path("Actual Rows").asLong()
              + node.path("Rows Removed by Filter").asLong()
              + node.path("Rows Removed by Index Recheck").asLong();
      String index = node.has("Index Name") ? " " + node.path("Index Name").asText() : "";
      for (JsonNode child : node.path("Plans")) {
        if (child.has("Index Name")) {
          index += " " + child.path("Index Name").asText();
        }
      }
      long loops = node.path("Actual Loops").asLong();
      scans.add(
          new Scan(
              node.path("Relation Name").asText(),
              node.path("Node Type").asText() + index,
              perLoop * loops,
              loops));
    }
    node.path("Plans").forEach(child -> scans.addAll(scans(child)));
    return scans;
  }

  /** start 뒤에 남은 실행 계획. 로그는 늦게 도착할 수 있어 늘지 않을 때까지 기다린다. */
  private List<JsonNode> plansAfter(int start) throws Exception {
    String text = logs().substring(start);
    for (String next = null; !text.equals(next) || !text.contains("\"Query Text\""); ) {
      next = text;
      Thread.sleep(150);
      text = logs().substring(start);
    }
    List<JsonNode> plans = new ArrayList<>();
    int from = 0;
    while ((from = text.indexOf("plan:\n", from)) >= 0) {
      from += "plan:\n".length();
      plans.add(objectMapper.readerFor(JsonNode.class).readTree(text.substring(from)));
    }
    return plans;
  }

  private static String logs() {
    return POSTGRES.getLogs(OutputFrame.OutputType.STDERR);
  }

  private static String daysAgo(int days) {
    // 92일 한도를 넘지 않게 1분을 뺀다.
    return OffsetDateTime.now().minusDays(days).plusMinutes(1).toString();
  }

  private MockHttpServletRequestBuilder search(String type, String keyword) throws Exception {
    return body(
        post("/api/v1/admin/customers/search"),
        type == null ? Map.of() : Map.of("searchType", type, "keyword", keyword));
  }

  private static MockHttpServletRequestBuilder audit() {
    return get("/api/v1/admin/audit-logs");
  }

  private static MockHttpServletRequestBuilder suspicious() {
    return get("/api/v1/admin/suspicious-transactions");
  }

  private static void psql(String database, String sql) {
    try {
      // vacuum은 트랜잭션 안에서 돌 수 없어 문장을 표준입력으로 하나씩 실행한다.
      var result =
          POSTGRES.execInContainer(
              "sh",
              "-c",
              "psql -q -v ON_ERROR_STOP=1 -U \"$1\" -d \"$2\" <<'SQL'\n" + sql + ";\nSQL",
              "psql",
              POSTGRES.getUsername(),
              database);
      assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }
}
