package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.support.reconciliation.domain.ReconciliationRun;
import com.jbank.support.reconciliation.repository.ReconciliationRunRepository;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/** 막힌 마감을 푸는 복구 SQL(REQ-19). 저장소의 파일을 그대로 실행한다. */
class GlRepairIntegrationTest extends AbstractAccountingIntegrationTest {

  private static final String D0 = "2026-11-02";
  private static final String D1 = "2026-11-03";

  private Account a;
  private Account b;

  @Autowired private ReconciliationRunRepository runs;

  @Autowired
  @Qualifier("ledgerReconciliationJob")
  private Job ledgerReconciliationJob;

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

  /** 이전 버전의 배치가 배포와 겹치거나 되돌렸을 때. 이전 버전이 보내는 INSERT를 지금 스키마에 그대로 실행한다. */
  @Test
  void 이전_버전이_쓴_거래와_계약을_받고_막은_뒤_복구하면_대사도_정상이다() throws Exception {
    jdbc.update("update accounts set current_balance_cache = 0");
    String time = D0 + "T13:00:00+09:00";
    previousVersionPost("DEPOSIT", null, a, "100000", key(), time);
    previousVersionPost("WITHDRAWAL", a, null, "3000", key(), time);
    Long contractId =
        jdbc.queryForObject(
            "insert into product_contracts (account_id, created_at, customer_id, maturity_at,"
                + " product_code, status, subscribed_at, subscription_amount)"
                + " values (?, now(), ?, now() + interval '1 year', ?, 'ACTIVE', now(), 50000)"
                + " returning contract_id",
            Long.class,
            a.getAccountId(),
            a.getCustomerId(),
            PRODUCT);
    previousVersionPost("WITHDRAWAL", a, null, "50000", "SUBSCRIBE-" + contractId, time);
    previousVersionPost("TRANSFER", a, b, "1000", key(), time);
    jdbc.update(
        "insert into pending_credits (account_id, amount, transaction_id) values (?, 1000, ?)",
        b.getAccountId(),
        lastTransactionId());
    jdbc.update(
        "update accounts set current_balance_cache = 46000 where account_id = ?", a.getAccountId());
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);
    assertThat(closings()).containsExactly(D0 + " BLOCKED MISMATCHED_ENTRIES 3 0");

    repair();
    closeUntil(D0);

    assertThat(closingOf(D0))
        .containsEntry("CASH", "100000/3000/97000")
        .containsEntry("TIME_DEPOSIT", "0/50000/50000")
        .containsEntry("TRANSFER_CLEARING", "0/1000/1000");
    jobLauncher.run(ledgerReconciliationJob, new JobParameters());
    ReconciliationRun run = runs.findFirstByOrderByRunIdDesc().orElseThrow();
    assertThat(run.getGeneralLedger().timeDepositMatched()).isTrue();
    assertThat(run.hasProblem()).isFalse();
  }

  private void previousVersionPost(
      String type, Account from, Account to, String amount, String key, String time) {
    Long transactionId =
        jdbc.queryForObject(
            "insert into transactions (amount, created_at, from_account_id, idempotency_key, memo,"
                + " processed_at, status, to_account_id, transaction_type)"
                + " values (?::numeric, now(), ?, ?, null, null, 'PENDING', ?, ?)"
                + " returning transaction_id",
            Long.class,
            amount,
            from == null ? null : from.getAccountId(),
            key,
            to == null ? null : to.getAccountId(),
            type);
    jdbc.update(
        "insert into ledger_entries (account_id, amount, balance_after_snapshot, created_at,"
            + " entry_type, occurred_at, transaction_id)"
            + " values (?, ?::numeric, 0, now(), ?, ?::timestamptz, ?)",
        from == null ? to.getAccountId() : from.getAccountId(),
        amount,
        from == null ? "CREDIT" : "DEBIT",
        time,
        transactionId);
    jdbc.update(
        "update transactions set processed_at = ?::timestamptz, status = 'COMPLETED'"
            + " where transaction_id = ?",
        time,
        transactionId);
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

  /** 이자 거래는 지급 기록의 세전 이자와 세금으로 두 줄을 다시 만든다. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "delete from gl_entries where transaction_id = ? and account_code = 'WITHHOLDING_TAX'",
        "delete from gl_entries where transaction_id = ? and account_code = 'INTEREST_EXPENSE'",
        "delete from gl_entries where transaction_id = ?",
        "update gl_entries set amount = 1 where transaction_id = ? and account_code = 'WITHHOLDING_TAX'",
        "update gl_entries set amount = 1 where transaction_id = ? and account_code = 'INTEREST_EXPENSE'",
        "update gl_entries set account_code = 'CASH' where transaction_id = ? and account_code = 'INTEREST_EXPENSE'",
        "update gl_entries set entry_type = 'DEBIT' where transaction_id = ?",
      })
  void 이자의_두_줄을_지급_기록으로_다시_만든다(String damage) {
    payMaturityOf("1000000");
    String expected = glHash();
    jdbc.update(damage, interestTransactionId());
    assertThat(glHash()).isNotEqualTo(expected);
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();
    repair();

    assertThat(glHash()).isEqualTo(expected);
    closeUntil(D0);
    assertThat(closingOf(D0)).containsEntry("WITHHOLDING_TAX", "0/4620/4620");
  }

  @Test
  void 기록도_은행_쪽_줄도_없는_이자는_고객_입금액으로_이자비용_한_줄을_만든다() {
    payMaturityOf("1000000");
    jdbc.update("delete from contract_payouts");
    jdbc.update("delete from gl_entries where transaction_id = ?", interestTransactionId());
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();
    closeUntil(D0);

    assertThat(closingOf(D0))
        .containsEntry("INTEREST_EXPENSE", "25380/0/25380")
        .doesNotContainKey("WITHHOLDING_TAX");
  }

  @Test
  void 중도해지와_미지급_원금도_거래_종류에_맞는_계정으로_다시_만든다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "5000"));
    at(D0 + "T14:00:00+09:00", () -> terminate(a, subscribe(a, "1000"), "1000"));
    at(
        D0 + "T15:00:00+09:00",
        () -> {
          Long contractId = subscribe(a, "2000");
          leaveUnpaid(contractId);
          receiveUnpaid(a, contractId);
        });
    String expected = glHash();
    assertThat(expected).contains("UNPAID_PRINCIPAL DEBIT 2000", "TIME_DEPOSIT DEBIT 1000");
    jdbc.update("delete from gl_entries");
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();

    assertThat(glHash()).isEqualTo(expected);
    closeUntil(D0);
  }

  @Test
  void 지급_기록과_고객_원장이_다른_이자는_고치지_않는다() {
    payMaturityOf("1000000");
    jdbc.update("update contract_payouts set income_tax = 4190");
    String before = glHash();
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();

    assertThat(glHash()).isEqualTo(before);
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void 있으면_안_되는_예수금_줄은_지우고_예수금으로_잘못_적힌_줄은_계정을_고친다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    Long extra = lastTransactionId();
    at(D0 + "T14:00:00+09:00", () -> deposit(a, "2000"));
    Long wrongAccount = lastTransactionId();
    String expected = glHash();
    jdbc.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " select transaction_id, 'WITHHOLDING_TAX', 'CREDIT', 10, occurred_at from gl_entries"
            + " where transaction_id = ?",
        extra);
    jdbc.update(
        "update gl_entries set account_code = 'WITHHOLDING_TAX' where transaction_id = ?",
        wrongAccount);
    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    repair();

    assertThat(glHash()).isEqualTo(expected);
    closeUntil(D0);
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

  private void payMaturityOf(String amount) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, amount));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, amount));
    at(D0 + "T15:00:00+09:00", this::payLastMaturity);
  }

  private Long interestTransactionId() {
    return jdbc.queryForObject(
        "select transaction_id from transactions where transaction_type = 'INTEREST'", Long.class);
  }

  private Long lastTransactionId() {
    return jdbc.queryForObject("select max(transaction_id) from transactions", Long.class);
  }

  /** 번호를 뺀 은행 쪽 기록 전부. */
  private String glHash() {
    return jdbc.queryForObject(
        "select string_agg(concat_ws(' ', transaction_id, account_code, entry_type, amount,"
            + " extract(epoch from occurred_at)), E'\\n' order by transaction_id, account_code) from gl_entries",
        String.class);
  }
}
