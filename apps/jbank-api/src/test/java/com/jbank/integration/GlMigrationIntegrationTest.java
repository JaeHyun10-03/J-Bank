package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

/** 이미 쌓인 거래를 기초잔액으로 옮기는 과정(REQ-05)과 이전 버전이 쓰는 자료의 호환(REQ-19). */
class GlMigrationIntegrationTest {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");

  private static final List<String> EXISTING_TABLES =
      List.of(
          "customers",
          "accounts",
          "transactions",
          "ledger_entries",
          "pending_credits",
          "products",
          "product_contracts");

  @BeforeAll
  static void start() {
    POSTGRES.start();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void 기존_거래에서_계정별_기초잔액을_만들고_기존_자료는_그대로다() {
    DriverManagerDataSource dataSource = newDatabase("existing");
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    flyway(dataSource).target("31").load().migrate();
    insertAccounts(jdbc);
    post(jdbc, "DEPOSIT", null, 1, "1000000", "k1");
    post(jdbc, "WITHDRAWAL", 1, null, "100000", "k2");
    contract(jdbc, 1, "200000", "ACTIVE");
    post(jdbc, "WITHDRAWAL", 1, null, "200000", "SUBSCRIBE-1");
    // 원금과 이자를 모두 받은 계약
    contract(jdbc, 2, "50000", "MATURED");
    post(jdbc, "WITHDRAWAL", 1, null, "50000", "SUBSCRIBE-2");
    post(jdbc, "MATURITY_PRINCIPAL", null, 1, "50000", "PRINCIPAL-2");
    post(jdbc, "INTEREST", null, 1, "1500", "INTEREST-2");
    // 예전 만기 배치가 이자만 주고 끝낸 계약
    contract(jdbc, 3, "30000", "MATURED");
    post(jdbc, "WITHDRAWAL", 1, null, "30000", "SUBSCRIBE-3");
    post(jdbc, "INTEREST", null, 1, "900", "INTEREST-3");
    transfer(jdbc, "10000", true);
    transfer(jdbc, "7000", false);
    List<String> before = EXISTING_TABLES.stream().map(table -> hash(jdbc, table)).toList();

    // 뒤의 마이그레이션은 기존 표에 열을 더한다.
    flyway(dataSource).target("33").load().migrate();

    assertThat(EXISTING_TABLES.stream().map(table -> hash(jdbc, table)).toList()).isEqualTo(before);
    assertThat(openingBalances(jdbc))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "CASH", "900000.00",
                "DEMAND_DEPOSIT", "665400.00",
                "TRANSFER_CLEARING", "7000.00",
                "TIME_DEPOSIT", "200000.00",
                "INTEREST_EXPENSE", "0.00",
                "UNPAID_PRINCIPAL", "30000.00",
                "RETAINED_EARNINGS", "-2400.00",
                "SUSPENSE", "0.00"));
    assertThat(
            jdbc.queryForObject(
                "select closing_type || ' ' || status || ' ' || (closing_date = (now() at time zone 'Asia/Seoul')::date)"
                    + " from daily_closings",
                String.class))
        .isEqualTo("OPENING CLOSED true");
    assertThat(jdbc.queryForObject("select count(*) from gl_entries", Long.class)).isZero();
  }

  // 키 형식을 제한하기 전에는 고객이 가입의 키를 먼저 써서 돈이 빠지지 않은 가입을 만들 수 있었다.
  @Test
  void 원인을_모르는_차액은_현금에_섞지_않고_따로_드러낸다() {
    DriverManagerDataSource dataSource = newDatabase("suspense");
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    flyway(dataSource).target("31").load().migrate();
    insertAccounts(jdbc);
    post(jdbc, "DEPOSIT", null, 1, "100000", "k1");
    post(jdbc, "WITHDRAWAL", 1, null, "1", "SUBSCRIBE-1");
    contract(jdbc, 1, "50000", "ACTIVE");

    flyway(dataSource).target("latest").load().migrate();

    assertThat(openingBalances(jdbc))
        .containsEntry("CASH", "99999.00")
        .containsEntry("DEMAND_DEPOSIT", "99999.00")
        .containsEntry("TIME_DEPOSIT", "50000.00")
        .containsEntry("SUSPENSE", "-50000.00");
  }

  @Test
  void 빈_DB는_모두_0원이다() {
    DriverManagerDataSource dataSource = newDatabase("empty");
    flyway(dataSource).target("latest").load().migrate();

    assertThat(openingBalances(new JdbcTemplate(dataSource)))
        .hasSize(8)
        .allSatisfy((account, balance) -> assertThat(balance).isEqualTo("0.00"));
  }

  /** 이전 버전의 배치가 아직 쓰는 중이면 끝나기를 기다렸다가 그 거래까지 넣는다. */
  @Test
  void 쓰는_중인_거래가_끝나기를_기다린_뒤_기초잔액을_만든다() throws Exception {
    DriverManagerDataSource dataSource = newDatabase("waiting");
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    flyway(dataSource).target("31").load().migrate();
    insertAccounts(jdbc);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<?> migration =
          new TransactionTemplate(new DataSourceTransactionManager(dataSource))
              .execute(
                  status -> {
                    jdbc.queryForList("select 1 from accounts where account_id = 1 for update");
                    Future<?> started =
                        executor.submit(() -> flyway(dataSource).target("latest").load().migrate());
                    // 같은 트랜잭션에서 보면 pg_stat_activity가 처음 읽은 값으로 굳는다.
                    awaitLockWait(new JdbcTemplate(dataSource("waiting")));
                    post(jdbc, "DEPOSIT", null, 1, "5000", "late");
                    return started;
                  });
      migration.get(30, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    assertThat(openingBalances(jdbc))
        .containsEntry("CASH", "5000.00")
        .containsEntry("DEMAND_DEPOSIT", "5000.00")
        .containsEntry("SUSPENSE", "0.00");
    assertThat(
            jdbc.queryForObject(
                "select bool_and(occurred_at < period_end) from ledger_entries, daily_closings",
                Boolean.class))
        .isTrue();
  }

  private static void awaitLockWait(JdbcTemplate jdbc) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    Integer waiting = 0;
    while (waiting == 0 && System.nanoTime() < deadline) {
      waiting =
          jdbc.queryForObject(
              "select count(*) from pg_stat_activity where datname = current_database()"
                  + " and wait_event_type = 'Lock' and query like '%LOCK TABLE accounts%'",
              Integer.class);
    }
    assertThat(waiting).as("마이그레이션이 쓰는 중인 거래를 기다려야 한다").isPositive();
  }

  private static Map<String, String> openingBalances(JdbcTemplate jdbc) {
    Map<String, String> balances = new TreeMap<>();
    jdbc.query(
        "select account_code, closing_balance from daily_closing_balances"
            + " join daily_closings using (closing_id) where closing_type = 'OPENING'",
        row -> {
          balances.put(row.getString(1), row.getBigDecimal(2).toPlainString());
        });
    return balances;
  }

  private static DriverManagerDataSource newDatabase(String name) {
    new JdbcTemplate(dataSource(POSTGRES.getDatabaseName())).execute("create database " + name);
    return dataSource(name);
  }

  private static DriverManagerDataSource dataSource(String database) {
    return new DriverManagerDataSource(
        POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName(), "/" + database),
        POSTGRES.getUsername(),
        POSTGRES.getPassword());
  }

  private static FluentConfiguration flyway(DriverManagerDataSource dataSource) {
    return Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
  }

  /** 행 수와 모든 열의 해시. */
  private static String hash(JdbcTemplate jdbc, String table) {
    return jdbc.queryForObject(
        "select count(*) || ':' || coalesce(md5(string_agg(row(%1$s)::text, '|' order by row(%1$s)::text)), '') from %1$s"
            .formatted(table),
        String.class);
  }

  private static void insertAccounts(JdbcTemplate jdbc) {
    jdbc.execute(
        """
        INSERT INTO customers (name, resident_reg_no_encrypted, resident_reg_no_hash, birth_date, phone_encrypted,
            address_encrypted, occupation, identity_verification_method, identity_verified_at, kyc_grade,
            aml_risk_level, status, login_id, password_hash)
        SELECT '고객' || i, 'enc', 'hash-' || i, DATE '1990-01-01', 'enc', 'enc', '회사원',
            'FACE_TO_FACE', now(), 'GENERAL', 'LOW', 'ACTIVE', 'user-' || i, 'hash'
        FROM generate_series(1, 2) i;
        INSERT INTO accounts (account_number, customer_id, account_type, status, current_balance_cache,
            hold_amount, opened_at)
        SELECT '110-' || customer_id, customer_id, 'CHECKING', 'ACTIVE', 0, 0, now() FROM customers;
        INSERT INTO products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)
        VALUES ('P', '정기예금', 0.03, 1, 12);
        """);
  }

  /** 이전 버전이 보내는 거래와 고객 원장의 INSERT. 은행 쪽 기록은 없다. */
  private static void post(
      JdbcTemplate jdbc, String type, Integer from, Integer to, String amount, String key) {
    jdbc.update(
        """
        WITH t AS (
            INSERT INTO transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key,
                status, processed_at, created_at)
            VALUES (?, ?, ?, ?::numeric, ?, 'COMPLETED', clock_timestamp(), clock_timestamp())
            RETURNING transaction_id, processed_at)
        INSERT INTO ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot,
            occurred_at, created_at)
        SELECT ?, transaction_id, ?, ?::numeric, 0, processed_at, processed_at FROM t
        """,
        type,
        from,
        to,
        amount,
        key,
        from == null ? to : from,
        from == null ? "CREDIT" : "DEBIT",
        amount);
  }

  private static void transfer(JdbcTemplate jdbc, String amount, boolean applied) {
    String key = "transfer-" + amount;
    post(jdbc, "TRANSFER", 1, 2, amount, key);
    jdbc.update(
        "insert into pending_credits (transaction_id, account_id, amount, applied_at)"
            + " select transaction_id, 2, amount, case when ? then now() end from transactions where idempotency_key = ?",
        applied,
        key);
    if (applied) {
      jdbc.update(
          "insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at, created_at)"
              + " select 2, transaction_id, 'CREDIT', amount, 0, now(), now() from transactions where idempotency_key = ?",
          key);
    }
  }

  private static void contract(JdbcTemplate jdbc, long id, String amount, String status) {
    jdbc.update(
        "insert into product_contracts (contract_id, customer_id, product_code, account_id, subscription_amount,"
            + " subscribed_at, maturity_at, status) values (?, 1, 'P', 1, ?::numeric, now(), now(), ?)",
        id,
        amount,
        status);
  }
}
