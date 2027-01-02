package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/** 예금 작업의 마이그레이션(V34~)이 이미 쌓인 자료를 어떻게 옮기는지(REQ-12). */
class DepositMigrationIntegrationTest {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");

  /** 이 작업 전부터 있던 열. 새 열을 빼고 비교한다. */
  private static final String CONTRACT_COLUMNS =
      "contract_id, customer_id, product_code, account_id, subscription_amount, subscribed_at, maturity_at, status,"
          + " created_at";

  @BeforeAll
  static void start() {
    POSTGRES.start();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void 가입_중인_계약에만_지금의_상품_조건을_채우고_만기_시각은_그대로다() {
    JdbcTemplate jdbc = databaseAtV33("terms");
    contract(jdbc, 1, "ACTIVE");
    contract(jdbc, 2, "MATURED");
    contract(jdbc, 3, "TERMINATED");
    List<String> before = contracts(jdbc);

    flyway(jdbc).target("latest").load().migrate();

    assertThat(contracts(jdbc)).isEqualTo(before);
    assertThat(terms(jdbc)).containsExactly("1 0.0300 12 V1", "2", "3");

    // 가입 조건은 그 뒤의 상품 변경을 따라가지 않는다.
    jdbc.update("update products set interest_rate = 0.01, contract_period_months = 6");
    assertThat(terms(jdbc)).containsExactly("1 0.0300 12 V1", "2", "3");
  }

  @Test
  void 이전_버전이_넣는_계약은_조건_없이_들어가고_일부만_채운_조건은_거절한다() {
    JdbcTemplate jdbc = databaseAtV33("previous");
    flyway(jdbc).target("latest").load().migrate();

    contract(jdbc, 1, "ACTIVE");

    assertThat(terms(jdbc)).containsExactly("1");
    assertThatThrownBy(() -> jdbc.update("update product_contracts set interest_rate = 0.03"))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void 이미_적힌_은행_쪽_기록은_그대로고_이전_버전의_한_줄도_계속_들어간다() {
    JdbcTemplate jdbc = databaseAtV33("entries");
    bankEntry(jdbc, 1, "INTEREST_EXPENSE");
    List<String> before = bankEntries(jdbc);

    flyway(jdbc).target("latest").load().migrate();

    assertThat(bankEntries(jdbc)).isEqualTo(before);
    assertThat(jdbc.queryForObject("select count(*) from contract_payouts", Long.class)).isZero();
    bankEntry(jdbc, 2, "INTEREST_EXPENSE");
    assertThatThrownBy(() -> bankLine(jdbc, 2, "CASH"))
        .isInstanceOf(DataIntegrityViolationException.class);
    bankLine(jdbc, 2, "WITHHOLDING_TAX");
    assertThat(bankEntries(jdbc)).hasSize(3);
  }

  @Test
  void 빈_DB에도_적용된다() {
    JdbcTemplate jdbc = newDatabase("empty");
    flyway(jdbc).target("latest").load().migrate();

    assertThat(contracts(jdbc)).isEmpty();
  }

  /** "계약번호 금리 개월수 규칙". 비어 있는 값은 빠진다. */
  private static List<String> terms(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "select concat_ws(' ', contract_id, interest_rate, contract_period_months, early_termination_rule)"
            + " from product_contracts order by contract_id",
        String.class);
  }

  private static List<String> contracts(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "select row(%s)::text from product_contracts order by contract_id"
            .formatted(CONTRACT_COLUMNS),
        String.class);
  }

  /** 고객 한 명, 계좌 한 개, 연 3% 12개월 상품이 있는 이전 버전의 DB. */
  private static JdbcTemplate databaseAtV33(String name) {
    JdbcTemplate jdbc = newDatabase(name);
    flyway(jdbc).target("33").load().migrate();
    jdbc.execute(
        """
        INSERT INTO customers (customer_id, name, resident_reg_no_encrypted, resident_reg_no_hash, birth_date,
            phone_encrypted, address_encrypted, occupation, identity_verification_method, identity_verified_at,
            kyc_grade, aml_risk_level, status, login_id, password_hash)
        VALUES (1, '고객', 'enc', 'hash', DATE '1990-01-01', 'enc', 'enc', '회사원', 'FACE_TO_FACE', now(),
            'GENERAL', 'LOW', 'ACTIVE', 'user', 'hash');
        INSERT INTO accounts (account_id, account_number, customer_id, account_type, status, current_balance_cache,
            hold_amount, opened_at)
        VALUES (1, '110-1', 1, 'CHECKING', 'ACTIVE', 0, 0, now());
        INSERT INTO products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)
        VALUES ('P', '정기예금', 0.03, 1, 12);
        """);
    return jdbc;
  }

  private static void bankEntry(JdbcTemplate jdbc, long id, String account) {
    jdbc.update(
        "insert into transactions (transaction_id, transaction_type, to_account_id, amount, idempotency_key, status)"
            + " values (?, 'INTEREST', 1, 100, ?, 'COMPLETED')",
        id,
        "INTEREST-" + id);
    bankLine(jdbc, id, account);
  }

  private static void bankLine(JdbcTemplate jdbc, long transactionId, String account) {
    jdbc.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " values (?, ?, 'DEBIT', 100, now())",
        transactionId,
        account);
  }

  private static List<String> bankEntries(JdbcTemplate jdbc) {
    return jdbc.queryForList(
        "select row(g.*)::text from gl_entries g order by gl_entry_id", String.class);
  }

  /** 이전 버전이 보내는 계약의 INSERT. */
  private static void contract(JdbcTemplate jdbc, long id, String status) {
    jdbc.update(
        "insert into product_contracts (contract_id, customer_id, product_code, account_id, subscription_amount,"
            + " subscribed_at, maturity_at, status, created_at)"
            + " values (?, 1, 'P', 1, 1000000, now(), now() + interval '200 days', ?, now())",
        id,
        status);
  }

  private static JdbcTemplate newDatabase(String name) {
    new JdbcTemplate(dataSource(POSTGRES.getDatabaseName())).execute("create database " + name);
    return new JdbcTemplate(dataSource(name));
  }

  private static DriverManagerDataSource dataSource(String database) {
    return new DriverManagerDataSource(
        POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + database),
        POSTGRES.getUsername(),
        POSTGRES.getPassword());
  }

  private static FluentConfiguration flyway(JdbcTemplate jdbc) {
    return Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/migration");
  }
}
