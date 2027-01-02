package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/** 어드민 기능 이전(V22)의 자료가 있는 DB를 올리고, 문서의 SQL로 되돌릴 준비를 하는 과정(REQ-18). */
class AdminMigrationIntegrationTest {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");
  private static final Path RUNBOOK = Path.of("../../docs/runbook");

  /** V22 시절의 열만 적은 INSERT. 이전 버전의 탐지 배치가 보내는 것과 같다. */
  private static final String OLD_SUSPICIOUS_INSERT =
      "insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at, created_at)"
          + " select transaction_id, from_account_id, ?, amount, '단일 거래 금액 초과', now(), now() from transactions";

  /** 이전 버전의 고액현금거래 배치가 보내는 것과 같다. */
  private static final String OLD_CTR_INSERT =
      "insert into ctr_report_queue (customer_id, account_id, transaction_date, total_cash_amount, status, created_at)"
          + " select customer_id, account_id, ?::date, 12000000, 'LOGGED', now() from accounts";

  @BeforeAll
  static void start() {
    POSTGRES.start();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void 기존_자료를_지키며_올라가고_되돌리기_SQL_뒤에는_관리자만_남는다() throws Exception {
    DriverManagerDataSource dataSource =
        new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    FluentConfiguration flyway =
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    flyway.target("22").load().migrate();
    insertOldData(jdbc);
    String operators = "operator_id, login_id, password_hash, status, token_version, created_at";
    String audit =
        "log_id, event_type, actor_type, actor_id, target_type, target_id, detail, occurred_at";
    String suspicious =
        "suspicious_transaction_id, transaction_id, account_id, rule_type, amount, detail, detected_at";
    List<String> before =
        List.of(
            hash(jdbc, "operators", operators),
            hash(jdbc, "audit_log", audit),
            hash(jdbc, "suspicious_transactions", suspicious),
            hash(jdbc, "accounts", "accounts"),
            hash(jdbc, "customers", "customers"));

    flyway.target("latest").load().migrate();

    assertThat(
            List.of(
                hash(jdbc, "operators", operators),
                hash(jdbc, "audit_log", audit),
                hash(jdbc, "suspicious_transactions", suspicious),
                hash(jdbc, "accounts", "accounts"),
                hash(jdbc, "customers", "customers")))
        .isEqualTo(before);
    assertThat(
            jdbc.queryForList(
                "select distinct role || ' ' || password_change_required from operators",
                String.class))
        .containsExactly("ADMIN false");
    assertThat(
            jdbc.queryForList(
                "select distinct case_status from suspicious_transactions", String.class))
        .containsExactly("OPEN");
    assertThat(jdbc.queryForObject("select count(request_id) from audit_log", Long.class)).isZero();

    // 이전 버전이 아직 떠 있는 동안 보내는 INSERT도 받는다.
    assertThat(jdbc.update(OLD_SUSPICIOUS_INSERT, "RAPID_REPEATED_TRANSFER")).isPositive();
    jdbc.update(
        "insert into operators (login_id, password_hash, status) values ('no-role', 'x', 'ACTIVE')");
    assertThat(
            jdbc.queryForObject(
                "select role from operators where login_id = 'no-role'", String.class))
        .isEqualTo("VIEWER");

    rollback(jdbc);
  }

  /** 어드민이 있던 버전(V29)의 배치 기록과 고액현금거래를 지킨다. 이전 버전이 보내는 INSERT도 받는다. */
  @Test
  void 배치_기록과_보고대상이_있는_V29도_그대로_올라간다() {
    String database = "from_v29";
    new JdbcTemplate(dataSource(POSTGRES.getDatabaseName())).execute("create database " + database);
    DriverManagerDataSource dataSource = dataSource(database);
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    FluentConfiguration flyway =
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    flyway.target("22").load().migrate();
    insertOldData(jdbc);
    flyway.target("29").load().migrate();
    jdbc.execute(
        """
        INSERT INTO batch_job_instance VALUES (1, 0, 'ledgerReconciliationJob', 'key');
        INSERT INTO batch_job_execution (job_execution_id, version, job_instance_id, create_time, status, exit_code)
        VALUES (1, 2, 1, now(), 'COMPLETED', 'COMPLETED');
        """);
    assertThat(jdbc.update(OLD_CTR_INSERT, "2026-12-30")).isPositive();
    List<String> tables =
        List.of(
            "batch_job_instance",
            "batch_job_execution",
            "ctr_report_queue",
            "accounts",
            "transactions",
            "audit_log",
            "suspicious_transactions",
            "operators");
    List<String> before = tables.stream().map(table -> hash(jdbc, table, table)).toList();

    flyway.target("latest").load().migrate();

    assertThat(tables.stream().map(table -> hash(jdbc, table, table)).toList()).isEqualTo(before);
    assertThat(jdbc.queryForObject("select count(*) from reconciliation_runs", Long.class))
        .isZero();
    assertThat(jdbc.update(OLD_CTR_INSERT, "2026-12-31")).isPositive();
  }

  private static DriverManagerDataSource dataSource(String database) {
    return new DriverManagerDataSource(
        POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + database),
        POSTGRES.getUsername(),
        POSTGRES.getPassword());
  }

  private static void rollback(JdbcTemplate jdbc) throws Exception {
    jdbc.update(
        """
        insert into operators (login_id, password_hash, status, role) values
          ('processor', 'x', 'ACTIVE', 'PROCESSOR'), ('left', 'x', 'DISABLED', 'PROCESSOR'),
          ('demo', '!', 'ACTIVE', 'DEMO')
        """);
    jdbc.update(
        "insert into account_release_requests (account_id, status, reason, requested_by, requested_at)"
            + " select (select min(account_id) from accounts), 'PENDING', '확인', operator_id, now()"
            + " from operators where login_id = 'processor'");
    // 되돌리기 전에 받은 토큰은 이 버전 번호를 담고 있다.
    jdbc.execute("create table issued_tokens as select operator_id, token_version from operators");

    jdbc.execute(Files.readString(RUNBOOK.resolve("admin-rollback.sql")));

    // 이전 버전이 토큰을 받아들이는 조건: 사용 중이고 토큰 버전이 같다.
    assertThat(acceptedByOldVersion(jdbc)).containsExactly("old-active");
    // 새로 로그인할 수 있는 조건: 사용 중이다.
    assertThat(activeOperators(jdbc)).containsExactly("old-active");
    assertThat(
            jdbc.queryForList("select distinct status from account_release_requests", String.class))
        .containsExactly("CANCELLED");

    jdbc.execute(Files.readString(RUNBOOK.resolve("admin-rollback-restore.sql")));

    assertThat(activeOperators(jdbc))
        .containsExactlyInAnyOrder("old-active", "no-role", "processor", "demo");
    assertThat(acceptedByOldVersion(jdbc)).containsExactly("old-active");
  }

  private static List<String> activeOperators(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "select login_id from operators where status = 'ACTIVE' order by operator_id",
        String.class);
  }

  private static List<String> acceptedByOldVersion(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "select o.login_id from operators o join issued_tokens t using (operator_id, token_version)"
            + " where o.status = 'ACTIVE' order by o.operator_id",
        String.class);
  }

  /** 행 수와 내용의 해시. 표 이름을 열 대신 넣으면 모든 열을 본다. */
  private static String hash(JdbcTemplate jdbc, String table, String columns) {
    return jdbc.queryForObject(
        "select count(*) || ':' || md5(string_agg(row(%1$s)::text, '|' order by row(%1$s)::text)) from %2$s"
            .formatted(columns, table),
        String.class);
  }

  private static void insertOldData(JdbcTemplate jdbc) {
    jdbc.execute(
        """
        INSERT INTO customers (name, resident_reg_no_encrypted, resident_reg_no_hash, birth_date, phone_encrypted,
            address_encrypted, occupation, identity_verification_method, identity_verified_at, kyc_grade,
            aml_risk_level, status, login_id, password_hash)
        SELECT '고객' || i, 'enc', 'hash-' || i, DATE '1990-01-01', 'enc', 'enc', '회사원',
            'FACE_TO_FACE', now(), 'GENERAL', 'LOW', 'ACTIVE', 'user-' || i, 'hash'
        FROM generate_series(1, 20) i;
        INSERT INTO accounts (account_number, customer_id, account_type, status, current_balance_cache,
            hold_amount, opened_at)
        SELECT '110-' || customer_id, customer_id, 'CHECKING', 'SUSPENDED', 1000, 0, now() FROM customers;
        INSERT INTO transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status)
        SELECT 'TRANSFER', account_id, account_id, 6000000, 'key-' || account_id, 'COMPLETED' FROM accounts;
        INSERT INTO operators (login_id, password_hash, status) VALUES
            ('old-active', 'hash', 'ACTIVE'), ('old-disabled', 'hash', 'DISABLED');
        INSERT INTO audit_log (event_type, actor_type, actor_id, target_type, target_id, detail, occurred_at)
        SELECT 'ACCOUNT_STATUS_CHANGED', 'OPERATOR', '1', 'ACCOUNT', account_id::text, '{"newStatus": "SUSPENDED"}', now()
        FROM accounts;
        """);
    jdbc.update(OLD_SUSPICIOUS_INSERT, "SINGLE_TRANSACTION_THRESHOLD_EXCEEDED");
  }
}
