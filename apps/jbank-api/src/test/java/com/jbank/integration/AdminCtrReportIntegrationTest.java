package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.global.paging.Cursor;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 고액현금거래 보고대상 조회(REQ-13). */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
class AdminCtrReportIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String PATH = "/api/v1/admin/ctr-reports";

  @BeforeEach
  void clear() {
    jdbcTemplate.execute("truncate ctr_report_queue, audit_log");
    resetDemoLimits();
  }

  @Test
  void 기간의_양_끝을_포함하고_거꾸로면_400이다() throws Exception {
    Session viewer = operator(OperatorRole.VIEWER);
    List<String> days = List.of("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04");
    for (String day : days) {
      saveReport(day);
    }

    assertThat(dates(viewer, get(PATH).param("from", "2026-12-02").param("to", "2026-12-03")))
        .containsExactly("2026-12-03", "2026-12-02");
    assertThat(dates(viewer, get(PATH).param("from", "2026-12-04"))).containsExactly("2026-12-04");
    assertThat(dates(viewer, get(PATH))).hasSize(4);
    assertThat(dates(viewer, get(PATH).param("from", "2027-01-01"))).isEmpty();
    String beforeDatabaseRange =
        new Cursor(OffsetDateTime.parse("-999999999-01-01T00:00Z"), 1).encode();
    for (MockHttpServletRequestBuilder wrong :
        List.of(
            get(PATH).param("from", "2026-12-03").param("to", "2026-12-02"),
            get(PATH).param("from", "20261203"),
            // DB가 담을 수 있는 날짜를 넘는 값.
            get(PATH).param("to", "+999999999-12-31"),
            get(PATH).param("from", "-999999999-01-01"),
            get(PATH).param("cursor", "%%%"),
            get(PATH).param("cursor", beforeDatabaseRange),
            get(PATH).param("size", "101"))) {
      assertThat(outcome(viewer, wrong)).isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
  }

  @Test
  void 같은_날의_보고대상도_빠짐과_중복_없이_이어_받는다() throws Exception {
    Session viewer = operator(OperatorRole.VIEWER);
    List<String> expected = new ArrayList<>();
    for (String day :
        List.of("2026-12-01", "2026-12-02", "2026-12-02", "2026-12-02", "2026-12-03")) {
      expected.add(0, saveReport(day).toString());
    }

    List<String> received = new ArrayList<>();
    String cursor = "";
    do {
      JsonNode page = ok(viewer, get(PATH).param("size", "2").param("cursor", cursor));
      page.path("content").forEach(row -> received.add(row.path("reportId").asText()));
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
      saveReport("2026-12-09"); // 받는 사이 앞에 새 행이 생겨도 밀리지 않는다.
    } while (cursor != null);

    assertThat(received).isEqualTo(expected);
  }

  @Test
  void 운영자의_열람은_기록하고_체험_계정에는_가려_주며_기록하지_않는다() throws Exception {
    Long reportId = saveReport("2026-12-01");
    Session viewer = operator(OperatorRole.VIEWER);
    jdbcTemplate.execute("truncate audit_log");

    JsonNode row = ok(viewer, get(PATH)).at("/content/0");
    assertThat(row.path("reportId").asText()).isEqualTo(reportId.toString());
    assertThat(row.path("customerName").asText()).isEqualTo("정민성");
    assertThat(row.path("accountNumber").asText()).startsWith("110-");
    assertThat(row.path("totalCashAmount").asText()).isEqualTo("12000000.00");
    assertThat(row.path("status").asText()).isEqualTo("LOGGED");
    assertThat(
            jdbcTemplate.queryForList(
                "select event_type || ' ' || (detail ->> 'screen') || ' ' || (detail ->> 'count') from audit_log",
                String.class))
        .containsExactly("PERSONAL_DATA_VIEWED CTR_REPORTS 1");

    Session demo = demo();
    jdbcTemplate.execute("truncate audit_log");
    JsonNode masked = ok(demo, get(PATH)).at("/content/0");
    assertThat(masked.path("customerName").asText()).contains("*").isNotEqualTo("정민성");
    assertThat(masked.path("accountNumber").asText())
        .contains("*")
        .isNotEqualTo(row.path("accountNumber").asText());
    assertThat(masked.path("totalCashAmount").asText()).isEqualTo("12000000.00");
    assertThat(jdbcTemplate.queryForObject("select count(*) from audit_log", Long.class)).isZero();
  }

  private List<String> dates(Session session, MockHttpServletRequestBuilder request)
      throws Exception {
    List<String> dates = new ArrayList<>();
    ok(session, request)
        .path("content")
        .forEach(row -> dates.add(row.path("transactionDate").asText()));
    return dates;
  }

  private Long saveReport(String day) {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Account account = saveAccount(customer.getCustomerId(), "0");
    return jdbcTemplate.queryForObject(
        "insert into ctr_report_queue (customer_id, account_id, transaction_date, total_cash_amount, status, created_at)"
            + " values (?, ?, ?::date, 12000000, 'LOGGED', now()) returning report_id",
        Long.class,
        customer.getCustomerId(),
        account.getAccountId(),
        day);
  }
}
