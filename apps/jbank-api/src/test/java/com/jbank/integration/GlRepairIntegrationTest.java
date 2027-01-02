package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** 막힌 마감을 푸는 복구 SQL(REQ-19). 저장소의 파일을 그대로 실행한다. */
class GlRepairIntegrationTest extends AbstractAccountingIntegrationTest {

  private static final String D0 = "2026-11-02";
  private static final String D1 = "2026-11-03";

  private Account a;
  private Account b;

  @BeforeEach
  void openBooks() {
    resetBooks(D0 + "T12:00:00+09:00");
    a = saveAccount();
    b = saveAccount();
  }

  @Test
  void 은행_쪽_기록_없이_쌓인_이전_버전의_거래를_모두_다시_만든다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "100000"));
    at(D0 + "T14:00:00+09:00", () -> withdraw(a, "3000"));
    at(D0 + "T15:00:00+09:00", () -> subscribe(a, "50000"));
    at(D0 + "T16:00:00+09:00", () -> payLastMaturity());
    at(D0 + "T17:00:00+09:00", () -> transfer(a, b, "1000"));
    String expected = glHash();
    // 이전 버전은 가입을 WITHDRAWAL로 적고 은행 쪽 기록을 남기지 않는다.
    jdbc.update(
        "update transactions set transaction_type = 'WITHDRAWAL' where transaction_type = 'SUBSCRIPTION'");
    jdbc.update("delete from gl_entries");
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();

    assertThat(glHash()).isEqualTo(expected);
    closeUntil(D0);
    assertThat(closingOf(D0))
        .containsEntry("CASH", "100000/3000/97000")
        .containsEntry("TIME_DEPOSIT", "50000/50000/0")
        .containsEntry("INTEREST_EXPENSE", "1500/0/1500");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "update gl_entries set amount = 1 where transaction_id = ?",
        "update gl_entries set occurred_at = occurred_at + interval '1 day' where transaction_id = ?",
        "update gl_entries set account_code = 'TIME_DEPOSIT' where transaction_id = ?",
        "update gl_entries set entry_type = 'CREDIT' where transaction_id = ?",
      })
  void 금액_시각_계정_차대변이_다른_기록을_고객_원장에_맞춘다(String damage) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    String expected = glHash();
    jdbc.update(damage, lastTransactionId());
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();
    assertThat(glHash()).isEqualTo(expected);
    repair();
    assertThat(glHash()).isEqualTo(expected);

    closeUntil(D0);
    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0");
  }

  @Test
  void 적어_둔_100건을_넘는_거래도_모두_고친다() {
    at(
        D0 + "T13:00:00+09:00",
        () -> {
          for (int i = 0; i < 101; i++) {
            deposit(a, "10");
          }
        });
    jdbc.update("delete from gl_entries");
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();
    closeUntil(D0);

    assertThat(closingOf(D0)).containsEntry("CASH", "1010/0/1010");
  }

  @Test
  void 늦게_들어온_거래와_그날_이후의_거래도_고친다() {
    closeUntil(D0);
    // 마감한 뒤에 마감한 구간의 시각으로 들어온 이전 버전의 거래
    at(D0 + "T23:00:00+09:00", () -> deposit(a, "500"));
    at(D0 + "T11:00:00+09:00", () -> deposit(a, "60"));
    at(D1 + "T10:00:00+09:00", () -> deposit(a, "7"));
    jdbc.update("delete from gl_entries");
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);

    repair();
    closeUntil(D1);

    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 4");
    assertThat(closingOf(D1)).containsEntry("CASH", "567/0/567");
  }

  @Test
  void 이체에_붙은_기록은_지우고_이미_마감한_거래는_건드리지_않는다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    closeUntil(D0);
    String closed = glHash();
    // 앞날에 보낸 이체에 다음 날의 시각으로 붙은 기록. 거래가 아니라 기록이 마감됐는지로 판단한다.
    at(D1 + "T10:00:00+09:00", () -> transfer(a, b, "4000"));
    jdbc.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " values (?, 'CASH', 'DEBIT', 4000, ?::timestamptz)",
        lastTransactionId(),
        D1 + "T10:00:00+09:00");
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);

    repair();

    assertThat(glHash()).isEqualTo(closed);
    closeUntil(D1);
    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 0");
  }

  @Test
  void 마감한_이체의_기록이_뒤늦게_붙어도_지운다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    at(D0 + "T14:00:00+09:00", () -> transfer(a, b, "4000"));
    Long transfer = lastTransactionId();
    closeUntil(D0);
    String closed = glHash();
    jdbc.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " values (?, 'CASH', 'DEBIT', 4000, ?::timestamptz)",
        transfer,
        D0 + "T14:00:00+09:00");
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);

    repair();

    assertThat(glHash()).isEqualTo(closed);
    closeUntil(D1);
  }

  @Test
  void 막힌_마감이_없거나_복원한_DB이면_아무것도_바꾸지_않는다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    closeUntil(D0);
    jdbc.update("delete from gl_entries");
    assertThatThrownBy(this::repair).hasMessageContaining("막힌 마감이 없어");

    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining("CLOSED_PERIOD_CHANGED");
    assertThatThrownBy(this::repair).hasMessageContaining("막힌 마감이 없어");
    assertThat(jdbc.queryForObject("select count(*) from gl_entries", Long.class)).isZero();
  }

  private void repair() {
    String sql;
    try {
      sql = Files.readString(Path.of("../../docs/runbook/accounting-repair.sql"));
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
    jdbc.execute(
        (java.sql.Connection connection) -> {
          try (var statement = connection.createStatement()) {
            statement.execute(sql);
          } catch (java.sql.SQLException e) {
            // 파일 안의 BEGIN이 연 트랜잭션을 닫아야 연결을 다시 쓸 수 있다.
            try (var rollback = connection.createStatement()) {
              rollback.execute("ROLLBACK");
            }
            throw e;
          }
          return null;
        });
  }

  private void payLastMaturity() {
    try {
      payMaturity(
          jdbc.queryForObject("select max(contract_id) from product_contracts", Long.class));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private Long lastTransactionId() {
    return jdbc.queryForObject("select max(transaction_id) from transactions", Long.class);
  }

  /** 번호를 뺀 은행 쪽 기록 전부. */
  private String glHash() {
    return jdbc.queryForObject(
        "select string_agg(concat_ws(' ', transaction_id, account_code, entry_type, amount,"
            + " extract(epoch from occurred_at)), E'\\n' order by transaction_id) from gl_entries",
        String.class);
  }
}
