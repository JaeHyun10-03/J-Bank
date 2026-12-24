package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/** 거래와 원장이 쌓인 V20 DB를 최신으로 올려도 기존 데이터가 그대로이고, 예약이체 표의 제약이 잘못된 상태를 막는지 확인한다. */
class CustomerScreensMigrationIntegrationTest {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");
  private static final List<String> TABLES =
      List.of(
          "customers",
          "accounts",
          "transactions",
          "ledger_entries",
          "pending_credits",
          "products",
          "product_contracts");

  private static JdbcTemplate jdbcTemplate;
  private static Map<String, String> before;
  private static Map<String, String> after;

  @BeforeAll
  static void migrate() {
    POSTGRES.start();
    DriverManagerDataSource dataSource =
        new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    jdbcTemplate = new JdbcTemplate(dataSource);
    FluentConfiguration flyway =
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    flyway.target("20").load().migrate();
    insertData();
    before = snapshot();
    flyway.target("latest").load().migrate();
    after = snapshot();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void 기존_행은_그대로이고_새_표는_비어_있다() {
    assertThat(before.values()).noneMatch(value -> value.startsWith("0:"));
    assertThat(after).isEqualTo(before);
    assertThat(jdbcTemplate.queryForObject("select count(*) from scheduled_transfers", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject("select count(*) from scheduled_transfer_runs", Long.class))
        .isZero();
  }

  @Test
  void 규칙에_어긋난_예약은_DB가_거절한다() {
    // 금액, 반복, 지정일, 종료일, 상태, 다음 예정일, 실행 시각, 인증 만료
    for (String values :
        List.of(
            "0, 'ONCE', null, null, 'ACTIVE', '2027-03-03', now(), null",
            "1, 'ONCE', 5, null, 'ACTIVE', '2027-03-03', now(), null",
            "1, 'ONCE', null, '2027-04-01', 'ACTIVE', '2027-03-03', now(), null",
            "1, 'MONTHLY', null, null, 'ACTIVE', '2027-03-03', now(), null",
            "1, 'MONTHLY', 32, null, 'ACTIVE', '2027-03-03', now(), null",
            "1, 'ONCE', null, null, 'DONE', null, null, null",
            // 인증 전·취소된 예약이 실행 대상이 되는 경우
            "1, 'ONCE', null, null, 'PENDING_OTP', '2027-03-03', now(), now()",
            "1, 'ONCE', null, null, 'CANCELLED', null, now(), null",
            "1, 'ONCE', null, null, 'ACTIVE', '2027-03-03', null, null",
            "1, 'ONCE', null, null, 'PENDING_OTP', '2027-03-03', null, null")) {
      assertThatThrownBy(() -> insertSchedule(values))
          .as(values)
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  void 같은_회차는_둘이_될_수_없고_거래_없는_성공은_거절한다() {
    Long id = insertSchedule("1, 'MONTHLY', 3, null, 'ACTIVE', DATE '2027-03-03', now(), null");
    insertRun(id, "2027-03-03", "RETRYING", null);
    assertThatThrownBy(() -> insertRun(id, "2027-03-03", "RETRYING", null))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertRun(id, "2027-04-03", "SUCCEEDED", null))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThatThrownBy(() -> insertRun(id, "2027-04-03", "FAILED", 1L))
        .isInstanceOf(DataIntegrityViolationException.class);
    insertRun(id, "2027-04-03", "SUCCEEDED", 1L);
    // 거래 하나를 두 회차의 결과로 쓸 수 없다.
    assertThatThrownBy(() -> insertRun(id, "2027-05-03", "SUCCEEDED", 1L))
        .isInstanceOf(DataIntegrityViolationException.class);
    jdbcTemplate.update("delete from scheduled_transfer_runs");
    jdbcTemplate.update("delete from scheduled_transfers");
  }

  private static Long insertSchedule(String values) {
    return jdbcTemplate.queryForObject(
        "insert into scheduled_transfers (customer_id, from_account_id, to_account_id, amount,"
            + " repeat_type, day_of_month, end_date, status, next_due_date, next_run_at,"
            + " otp_expires_at, start_date, idempotency_key, created_at, updated_at) values (1, 1, 2, "
            + values
            + ", '2027-03-03', gen_random_uuid()::text, now(), now()) returning scheduled_transfer_id",
        Long.class);
  }

  private static void insertRun(Long id, String dueDate, String status, Long transactionId) {
    jdbcTemplate.update(
        "insert into scheduled_transfer_runs (scheduled_transfer_id, due_date, status,"
            + " transaction_key, transaction_id, first_attempted_at, last_attempted_at, created_at)"
            + " values (?, ?::date, ?, gen_random_uuid()::text, ?, now(), now(), now())",
        id,
        dueDate,
        status,
        transactionId);
  }

  /** 표마다 행 수와 전체 내용의 해시를 함께 남겨, 수는 같고 값만 바뀐 경우도 잡는다. */
  private static Map<String, String> snapshot() {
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

  private static void insertData() {
    jdbcTemplate.execute(
        """
        INSERT INTO customers (name, resident_reg_no_encrypted, resident_reg_no_hash, birth_date, phone_encrypted,
            address_encrypted, occupation, identity_verification_method, identity_verified_at, kyc_grade,
            aml_risk_level, status, login_id, password_hash)
        SELECT '고객' || i, 'enc', 'hash-' || i, DATE '1990-01-01', 'enc', 'enc', '회사원',
            'FACE_TO_FACE', now(), 'GENERAL', 'LOW', 'ACTIVE', 'user-' || i, 'hash'
        FROM generate_series(1, 20) i;
        INSERT INTO accounts (account_number, customer_id, account_type, status, current_balance_cache,
            hold_amount, opened_at)
        SELECT '110-' || customer_id, customer_id, 'CHECKING', 'ACTIVE', 1000, 0, now() FROM customers;
        INSERT INTO products (product_code, product_name, interest_rate, min_subscription_amount,
            contract_period_months) VALUES ('SAV', '정기예금', 0.0320, 10000, 12);
        INSERT INTO product_contracts (customer_id, product_code, account_id, subscription_amount,
            subscribed_at, maturity_at, status)
        SELECT customer_id, 'SAV', account_id, 10000, now(), now() + INTERVAL '1 year', 'ACTIVE' FROM accounts;
        INSERT INTO transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key,
            status, memo, processed_at)
        SELECT 'TRANSFER', account_id, account_id % 20 + 1, 100, 'key-' || account_id, 'COMPLETED', '메모', now()
        FROM accounts;
        INSERT INTO ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot,
            occurred_at)
        SELECT from_account_id, transaction_id, 'DEBIT', amount, 900, now() FROM transactions;
        INSERT INTO pending_credits (transaction_id, account_id, amount)
        SELECT transaction_id, to_account_id, amount FROM transactions;
        """);
  }
}
