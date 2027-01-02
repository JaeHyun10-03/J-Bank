package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.batch.fds.FdsDetectionTasklet;
import com.jbank.customer.domain.KycGrade;
import com.jbank.support.fds.repository.SuspiciousTransactionRepository;
import com.jbank.testsupport.LockWaits;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** 이상거래 담당과 결론(REQ-12), 요약 건수. 실제 탐지 배치가 만든 행으로 확인한다. */
class SuspiciousTransactionCaseIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String LIST = "/api/v1/admin/suspicious-transactions";
  private static final String CONFLICT = "409 COMMON_005_CONFLICT";

  @Autowired private SuspiciousTransactionRepository suspiciousTransactionRepository;
  @Autowired private TransactionRepository transactionRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private Session processor;
  private Session other;
  private Session admin;
  private Account account;
  private String id;

  @BeforeEach
  void setUp() throws Exception {
    processor = operator(OperatorRole.PROCESSOR);
    other = operator(OperatorRole.PROCESSOR);
    admin = operator(OperatorRole.ADMIN);
    account = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0");
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, processed_at)"
            + " values ('TRANSFER', ?, ?, 7000000, ?, 'COMPLETED', '2026-08-20T14:00:00+09:00')",
        account.getAccountId(),
        account.getAccountId(),
        UUID.randomUUID().toString());
    detect();
    id =
        jdbcTemplate.queryForObject(
            "select suspicious_transaction_id::text from suspicious_transactions where account_id = ?",
            String.class,
            account.getAccountId());
  }

  @Test
  void 맡은_사람이_담당자가_되고_결론_뒤에는_바꿀_수_없다() throws Exception {
    assertThat(row()).isEqualTo("OPEN null null null");
    assertThat(outcome(processor, conclude("CLEARED", "메모"))).isEqualTo(CONFLICT);

    JsonNode assigned = ok(processor, assign());
    assertThat(assigned.path("status").asText()).isEqualTo("INVESTIGATING");
    assertThat(assigned.path("assignedTo").asText()).isEqualTo(processor.id().toString());
    assertThat(assigned.path("accountNumber").asText()).isEqualTo(account.getAccountNumber());
    assertThat(outcome(processor, assign())).isEqualTo(CONFLICT);
    assertThat(outcome(admin, assign())).isEqualTo(CONFLICT);
    assertThat(outcome(other, conclude("CONFIRMED", "메모"))).isEqualTo("403 COMMON_003_FORBIDDEN");

    for (MockHttpServletRequestBuilder invalid :
        List.of(
            conclude("CONFIRMED", " "),
            conclude("CONFIRMED", "가".repeat(501)),
            conclude("OPEN", "메모"),
            conclude("INVESTIGATING", "메모"))) {
      assertThat(outcome(processor, invalid)).isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }

    String memo = "가".repeat(500);
    assertThat(ok(processor, conclude("CONFIRMED", memo)).path("memo").asText()).isEqualTo(memo);
    for (Session session : List.of(processor, admin)) {
      assertThat(outcome(session, conclude("CLEARED", "번복"))).isEqualTo(CONFLICT);
      assertThat(outcome(session, assign())).isEqualTo(CONFLICT);
    }
    assertThat(row()).isEqualTo("CONFIRMED " + processor.id() + " " + processor.id() + " " + memo);
    // 확정만으로 계좌를 막지 않는다.
    assertThat(
            jdbcTemplate.queryForObject(
                "select status from accounts where account_id = ?",
                String.class,
                account.getAccountId()))
        .isEqualTo("ACTIVE");
    assertThat(
            jdbcTemplate.queryForList(
                "select actor_id || ' ' || (detail->>'previousStatus') || ' ' || (detail->>'newStatus') || ' ' ||"
                    + " (detail - 'previousStatus' - 'newStatus')::text from audit_log"
                    + " where event_type = 'SUSPICIOUS_CASE_CHANGED' and target_id = ? order by log_id",
                String.class,
                id))
        .containsExactly(
            processor.id() + " OPEN INVESTIGATING {}",
            processor.id() + " INVESTIGATING CONFIRMED {}");
  }

  @Test
  void 담당자가_중지되면_관리자가_결론을_낸다() throws Exception {
    ok(processor, assign());
    jdbcTemplate.update(
        "update operators set status = 'DISABLED' where operator_id = ?", processor.id());
    assertThat(outcome(processor, conclude("CLEARED", "정상"))).startsWith("401");
    ok(admin, conclude("CLEARED", "정상"));
    assertThat(row()).isEqualTo("CLEARED " + processor.id() + " " + admin.id() + " 정상");
  }

  @Test
  void 동시에_맡으면_한_명만_담당자가_된다() throws Exception {
    var outcome =
        LockWaits.run(transactionTemplate, jdbcTemplate, () -> send(processor), () -> send(other));
    assertThat(outcome.first()).isEqualTo("200");
    assertThat(outcome.second()).isEqualTo(CONFLICT);
    assertThat(row()).isEqualTo("INVESTIGATING " + processor.id() + " null null");
  }

  @Test
  void 탐지를_다시_돌려도_처리_결과가_그대로다() throws Exception {
    ok(processor, assign());
    ok(processor, conclude("CLEARED", "본인 확인"));
    String before = row();

    detect();

    assertThat(row()).isEqualTo(before);
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from suspicious_transactions where account_id = ?",
                Integer.class,
                account.getAccountId()))
        .isEqualTo(1);
  }

  @Test
  void 처리_상태로_거르고_요약은_할_일만_센다() throws Exception {
    JsonNode before = ok(processor, get("/api/v1/admin/summary"));
    assertThat(openIds()).contains(id);

    ok(processor, assign());
    assertThat(openIds()).doesNotContain(id);
    jdbcTemplate.update(
        "update accounts set status = 'SUSPENDED' where account_id = ?", account.getAccountId());
    jdbcTemplate.update(
        "insert into account_release_requests (account_id, status, reason, requested_by, requested_at)"
            + " values (?, 'PENDING', '확인', ?, now())",
        account.getAccountId(),
        processor.id());

    JsonNode after = ok(processor, get("/api/v1/admin/summary"));
    assertThat(difference(before, after, "openSuspiciousTransactions")).isEqualTo(-1);
    assertThat(difference(before, after, "pendingReleaseRequests")).isEqualTo(1);
    assertThat(difference(before, after, "suspendedAccounts")).isEqualTo(1);
    assertThat(outcome(processor, get(LIST).param("status", "NONE"))).startsWith("400");
  }

  private static long difference(JsonNode before, JsonNode after, String field) {
    return after.path(field).asLong() - before.path(field).asLong();
  }

  private List<String> openIds() throws Exception {
    return ok(processor, get(LIST).param("status", "OPEN").param("size", "100"))
        .path("content")
        .findValuesAsText("suspiciousTransactionId");
  }

  private void detect() {
    new FdsDetectionTasklet(
            transactionRepository,
            suspiciousTransactionRepository,
            LocalDate.of(2026, 8, 20),
            new BigDecimal("5000000"),
            5,
            1000,
            new BigDecimal("3000000"))
        .execute(null, null);
  }

  private String row() {
    return jdbcTemplate.queryForObject(
        "select concat_ws(' ', case_status, coalesce(assigned_to::text, 'null'), coalesce(concluded_by::text, 'null'),"
            + " coalesce(conclusion_memo, 'null')) from suspicious_transactions where suspicious_transaction_id = ?",
        String.class,
        Long.valueOf(id));
  }

  private String send(Session session) {
    try {
      return outcome(session, assign());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private MockHttpServletRequestBuilder assign() {
    return post(LIST + "/" + id + "/assign");
  }

  private MockHttpServletRequestBuilder conclude(String result, String memo) throws Exception {
    return body(post(LIST + "/" + id + "/conclude"), Map.of("result", result, "memo", memo));
  }
}
