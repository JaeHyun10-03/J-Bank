package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

/** 고객·계좌·계약이 있는 V18 DB를 최신으로 올려도 기존 데이터가 그대로인지 확인한다(완료 기준 5). */
class OperatorMigrationIntegrationTest {

  private static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");
  private static final List<String> TABLES =
      List.of("customers", "accounts", "products", "product_contracts");

  @BeforeAll
  static void start() {
    POSTGRES.start();
  }

  @AfterAll
  static void stop() {
    POSTGRES.stop();
  }

  @Test
  void V18까지_쌓인_데이터가_있어도_최신으로_올라가고_기존_행이_그대로다() {
    DriverManagerDataSource dataSource =
        new DriverManagerDataSource(
            POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
    FluentConfiguration flyway =
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    flyway.target("18").load().migrate();
    insertData(jdbcTemplate);
    Map<String, String> before = snapshot(jdbcTemplate);

    var result = flyway.target("latest").load().migrate();

    assertThat(result.success).isTrue();
    assertThat(result.migrationsExecuted).isPositive();
    assertThat(snapshot(jdbcTemplate)).isEqualTo(before);
    assertThat(jdbcTemplate.queryForObject("select count(*) from operators", Long.class)).isZero();
  }

  /** 표마다 행 수와 전체 내용의 해시를 함께 남겨, 수는 같고 값만 바뀐 경우도 잡는다. */
  private static Map<String, String> snapshot(JdbcTemplate jdbcTemplate) {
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

  private static void insertData(JdbcTemplate jdbcTemplate) {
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
        SELECT customer_id, 'SAV', account_id, 10000, now(), now() + INTERVAL '1 year',
            CASE WHEN account_id % 2 = 0 THEN 'ACTIVE' ELSE 'MATURED' END FROM accounts;
        """);
  }
}
