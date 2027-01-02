package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.KycGrade;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/** 배치 실행 현황, 원장 대사 결과, 요약의 경고(REQ-09·11·12). */
class AdminBatchIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String JOBS = "/api/v1/admin/batch/jobs";
  private static final String EXECUTIONS = "/api/v1/admin/batch/executions";
  private static final String RECONCILIATIONS = "/api/v1/admin/reconciliations";
  private static final String SUMMARY = "/api/v1/admin/summary";

  @Autowired private JobLauncher jobLauncher;

  @Autowired
  @Qualifier("ledgerReconciliationJob")
  private Job ledgerReconciliationJob;

  private Session viewer;
  private long nextId = 1000;

  @BeforeEach
  void clear() throws Exception {
    jdbcTemplate.execute(
        "truncate batch_job_instance, batch_job_execution, batch_job_execution_params,"
            + " batch_step_execution, batch_step_execution_context, batch_job_execution_context,"
            + " reconciliation_mismatches, reconciliation_runs");
    viewer = operator(OperatorRole.VIEWER);
  }

  @Test
  void 실행한_적이_없어도_다섯_잡이_모두_나온다() throws Exception {
    JsonNode jobs = ok(viewer, get(JOBS));

    assertThat(jobs).hasSize(5);
    for (JsonNode job : jobs) {
      assertThat(job.path("lastExecution").isNull()).isTrue();
      assertThat(job.path("lastSuccessRunDate").isNull()).isTrue();
      assertThat(job.path("lastSucceededAt").isNull()).isTrue();
    }
    assertThat(ok(viewer, get(EXECUTIONS)).path("content")).isEmpty();
  }

  @Test
  void 실행의_결과를_구분해서_보여준다() throws Exception {
    LocalDateTime now = LocalDateTime.now();
    String job = "interestMaturityJob";
    insert(job, "2026-12-30", "COMPLETED", "COMPLETED", "", now.minusDays(3));
    insert(job, "2026-12-31", "FAILED", "FAILED", "abandoned at boot", now.minusDays(2));
    insert(
        job,
        "2026-12-31",
        "FAILED",
        "FAILED",
        "org.springframework.dao.DataIntegrityViolationException: Key (login_id)=(MARKVALUE)\n\tat x.Y.z(Y.java:1)",
        now.minusDays(1));
    insert(job, null, "COMPLETED", "NOOP", "All steps already completed", now.minusHours(3));
    insert(job, "2027-01-01", "STARTED", "UNKNOWN", "", now.minusMinutes(31));
    insert(job, "2027-01-01", "STARTED", "UNKNOWN", "", now.minusMinutes(29));
    // 예외 이름으로 시작하지 않는 메시지에서는 아무것도 꺼내지 않는다.
    insert(job, "2027-01-01", "FAILED", "FAILED", "MARKVALUE 실패", now);

    JsonNode content = ok(viewer, get(EXECUTIONS)).path("content");

    assertThat(content)
        .extracting(row -> row.path("status").asText() + " " + row.path("errorType").asText())
        .containsExactly(
            "FAILED null",
            "RUNNING null",
            "STALLED null",
            "NOT_CHECKED null",
            "FAILED org.springframework.dao.DataIntegrityViolationException",
            "ABANDONED null",
            "SUCCEEDED null");
    assertThat(content.toString()).doesNotContain("MARK");
    JsonNode last = jobNamed("INTEREST_MATURITY");
    assertThat(last.at("/lastExecution/status").asText()).isEqualTo("FAILED");
    assertThat(last.path("lastSuccessRunDate").asText()).isEqualTo("2026-12-30");
  }

  @Test
  void 이력은_잡으로_거르고_이어_받는다() throws Exception {
    for (int i = 0; i < 5; i++) {
      insert(
          "ctrDetectionJob",
          "2026-12-0" + (i + 1),
          "COMPLETED",
          "COMPLETED",
          "",
          LocalDateTime.now());
      insert("fdsDetectionJob", null, "COMPLETED", "COMPLETED", "", LocalDateTime.now());
    }

    List<String> runDates = new ArrayList<>();
    String cursor = "";
    do {
      JsonNode page =
          ok(
              viewer,
              get(EXECUTIONS)
                  .param("job", "CTR_DETECTION")
                  .param("size", "2")
                  .param("cursor", cursor));
      page.path("content").forEach(row -> runDates.add(row.path("runDate").asText()));
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
    } while (cursor != null);

    assertThat(runDates)
        .containsExactly("2026-12-05", "2026-12-04", "2026-12-03", "2026-12-02", "2026-12-01");
    assertThat(outcome(viewer, get(EXECUTIONS).param("job", "MARK")))
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
  }

  // 시간대 없는 열을 잘못 읽으면 한국 시간대와 UTC에서 9시간 어긋난다.
  @ParameterizedTest
  @ValueSource(strings = {"UTC", "Asia/Seoul"})
  void 실제_실행의_시각이_맞다(String zone) throws Exception {
    TimeZone original = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone(zone));
    try {
      OffsetDateTime before = OffsetDateTime.now().minusSeconds(1);
      jobLauncher.run(ledgerReconciliationJob, new JobParameters());
      JsonNode job = jobNamed("LEDGER_RECONCILIATION");

      assertThat(job.at("/lastExecution/status").asText()).isEqualTo("SUCCEEDED");
      assertThat(job.path("lastSuccessRunDate").isNull()).isTrue();
      for (String field :
          List.of("/lastExecution/startedAt", "/lastExecution/endedAt", "/lastSucceededAt")) {
        assertThat(OffsetDateTime.parse(job.at(field).asText()))
            .isBetween(before, OffsetDateTime.now().plusSeconds(1));
      }
    } finally {
      TimeZone.setDefault(original);
    }
  }

  @Test
  void 실제로_실패한_잡의_오류_종류를_준다() throws Exception {
    jdbcTemplate.execute(
        "alter table reconciliation_runs add constraint force_failure check (run_id < 0)");
    try {
      jobLauncher.run(ledgerReconciliationJob, new JobParameters());
    } finally {
      jdbcTemplate.execute("alter table reconciliation_runs drop constraint force_failure");
    }

    JsonNode last = jobNamed("LEDGER_RECONCILIATION").path("lastExecution");
    assertThat(last.path("status").asText()).isEqualTo("FAILED");
    assertThat(last.path("errorType").asText())
        .isEqualTo("org.springframework.dao.DataIntegrityViolationException");
    assertThat(ok(viewer, get(SUMMARY)).path("failedBatchJobs").asInt()).isEqualTo(1);
  }

  @Test
  void 요약은_대사_기록_없음과_정상과_문제를_구분한다() throws Exception {
    assertThat(ok(viewer, get(SUMMARY)).path("reconciliation").asText()).isEqualTo("NO_RECORD");

    jobLauncher.run(ledgerReconciliationJob, new JobParameters());
    JsonNode summary = ok(viewer, get(SUMMARY));
    assertThat(summary.path("reconciliation").asText()).isEqualTo("OK");
    assertThat(summary.path("failedBatchJobs").asInt()).isZero();

    Account account = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "70.00");
    try {
      jobLauncher.run(ledgerReconciliationJob, new JobParameters());
    } finally {
      jdbcTemplate.update("delete from accounts where account_id = ?", account.getAccountId());
    }
    assertThat(ok(viewer, get(SUMMARY)).path("reconciliation").asText()).isEqualTo("PROBLEM");

    JsonNode newest = ok(viewer, get(RECONCILIATIONS)).path("content").path(0);
    assertThat(newest.path("problem").asBoolean()).isTrue();
    assertThat(newest.path("mismatchedAccounts").asInt()).isEqualTo(1);
    JsonNode detail =
        ok(viewer, get(RECONCILIATIONS + "/" + newest.path("reconciliationId").asText()));
    assertThat(detail.path("mismatches")).hasSize(1);
    assertThat(detail.at("/mismatches/0/accountId").asText())
        .isEqualTo(account.getAccountId().toString());
    assertThat(detail.at("/mismatches/0/cachedBalance").asText()).isEqualTo("70.00");
    assertThat(detail.at("/mismatches/0/ledgerBalance").asText()).isEqualTo("0.00");
    assertThat(detail.at("/generalLedger/balanced").asBoolean()).isTrue();
    assertThat(detail.at("/generalLedger/pendingLateEntryCount").asInt()).isZero();
  }

  @Test
  void 오래_반영되지_않은_입금과_이체_불일치도_문제로_알린다() throws Exception {
    for (String values : List.of("0, 0, 1", "100, 0, 0")) {
      jdbcTemplate.execute(
          "insert into reconciliation_runs (finished_at, checked_accounts, mismatched_accounts,"
              + " transfer_debit_total, transfer_credit_total, stale_credit_count,"
              + " unapplied_credit_total, transfer_balanced) select now(), 1, 0, d, c, s, 0, d = c"
              + " from (values ("
              + values
              + ")) v(d, c, s)");

      assertThat(ok(viewer, get(SUMMARY)).path("reconciliation").asText())
          .as(values)
          .isEqualTo("PROBLEM");
    }
  }

  @Test
  void 은행_쪽_검사의_문제도_알리고_검사하지_않던_때의_결과는_비워_준다() throws Exception {
    String insert =
        "insert into reconciliation_runs (finished_at, checked_accounts, mismatched_accounts,"
            + " transfer_debit_total, transfer_credit_total, stale_credit_count,"
            + " unapplied_credit_total, transfer_balanced, gl_debit_total, gl_credit_total,"
            + " time_deposit_balance, active_contract_total, closed_deposit_balance,"
            + " closed_ledger_total, pending_late_entry_count)"
            + " values (now(), 1, 0, 0, 0, 0, 0, true, ";
    for (String values :
        List.of("5, 4, 1, 1, 2, 2, 0", "5, 5, 1, 0, 2, 2, 0", "5, 5, 1, 1, 2, 3, 0")) {
      jdbcTemplate.execute(insert + values + ")");
      assertThat(ok(viewer, get(SUMMARY)).path("reconciliation").asText())
          .as(values)
          .isEqualTo("PROBLEM");
    }

    jdbcTemplate.execute(insert + "null, null, null, null, null, null, null)");
    assertThat(ok(viewer, get(SUMMARY)).path("reconciliation").asText()).isEqualTo("OK");
    String id = ok(viewer, get(RECONCILIATIONS)).at("/content/0/reconciliationId").asText();
    assertThat(ok(viewer, get(RECONCILIATIONS + "/" + id)).path("generalLedger").isNull()).isTrue();
  }

  @Test
  void 대사_결과는_최신순으로_이어_받고_없는_번호는_404다() throws Exception {
    for (int i = 0; i < 3; i++) {
      jobLauncher.run(ledgerReconciliationJob, new JobParameters());
    }

    JsonNode first = ok(viewer, get(RECONCILIATIONS).param("size", "2"));
    JsonNode second =
        ok(
            viewer,
            get(RECONCILIATIONS)
                .param("size", "2")
                .param("cursor", first.path("nextCursor").asText()));
    List<Long> ids = new ArrayList<>();
    first.path("content").forEach(row -> ids.add(row.path("reconciliationId").asLong()));
    second.path("content").forEach(row -> ids.add(row.path("reconciliationId").asLong()));

    assertThat(ids).hasSize(3).isSortedAccordingTo(Comparator.reverseOrder());
    assertThat(second.path("nextCursor").isNull()).isTrue();
    assertThat(outcome(viewer, get(RECONCILIATIONS + "/999999")))
        .isEqualTo("404 COMMON_004_NOT_FOUND");
  }

  private JsonNode jobNamed(String name) throws Exception {
    for (JsonNode job : ok(viewer, get(JOBS))) {
      if (job.path("job").asText().equals(name)) {
        return job;
      }
    }
    throw new AssertionError(name + " 없음");
  }

  private void insert(
      String job,
      String runDate,
      String status,
      String exitCode,
      String message,
      LocalDateTime startedAt) {
    long id = nextId++;
    jdbcTemplate.update(
        "insert into batch_job_instance (job_instance_id, version, job_name, job_key) values (?, 0, ?, ?)",
        id,
        job,
        String.valueOf(id));
    jdbcTemplate.update(
        "insert into batch_job_execution (job_execution_id, version, job_instance_id, create_time, start_time,"
            + " end_time, status, exit_code, exit_message) values (?, 0, ?, ?, ?, ?, ?, ?, ?)",
        id,
        id,
        startedAt,
        startedAt,
        status.equals("STARTED") ? null : startedAt.plusSeconds(1),
        status,
        exitCode,
        message);
    if (runDate != null) {
      jdbcTemplate.update(
          "insert into batch_job_execution_params values (?, 'runDate', 'java.lang.String', ?, 'Y')",
          id,
          runDate);
    }
  }
}
