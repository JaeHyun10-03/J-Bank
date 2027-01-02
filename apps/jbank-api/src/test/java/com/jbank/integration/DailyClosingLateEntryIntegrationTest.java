package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.batch.interest.MaturedContractInterestItemProcessor;
import com.jbank.batch.interest.MaturedContractInterestItemWriter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 마감한 구간의 시각을 가지고 마감 뒤에 저장된 거래(REQ-21). */
class DailyClosingLateEntryIntegrationTest extends AbstractAccountingIntegrationTest {

  private static final String D0 = "2026-11-02";
  private static final String D1 = "2026-11-03";
  private static final String D2 = "2026-11-04";
  private static final String D5 = "2026-11-07";

  @Autowired private PlatformTransactionManager transactionManager;
  @Autowired private MaturedContractInterestItemProcessor maturityProcessor;
  @Autowired private MaturedContractInterestItemWriter maturityWriter;

  private Account a;
  private Account b;

  @BeforeEach
  void openBooks() {
    resetBooks(D0 + "T12:00:00+09:00");
    a = saveAccount();
    b = saveAccount();
    at(D0 + "T12:30:00+09:00", () -> deposit(a, "10000"));
  }

  @Test
  void 마감_뒤에_커밋한_입금과_이체는_다음_마감에_한_번만_들어간다() throws Exception {
    commitAfter(
        () -> closeUntil(D0),
        () ->
            at(
                D0 + "T23:59:59+09:00",
                () -> {
                  deposit(a, "500");
                  transfer(a, b, "300");
                }));
    assertThat(closingOf(D0)).containsEntry("CASH", "10000/0/10000").hasSize(2);
    String closed = hashOf(D0);
    at(D1 + "T10:00:00+09:00", () -> deposit(a, "20"));
    at(D1 + "T11:00:00+09:00", () -> apply(b));

    closeUntil(D2);

    // 입금은 고객과 은행 쪽의 두 줄, 이체는 보낸 쪽의 한 줄이다.
    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 3", D2 + " CLOSED 0 0");
    assertThat(closingOf(D1))
        .containsEntry("CASH", "520/0/10520")
        .containsEntry("DEMAND_DEPOSIT", "300/820/10520")
        .containsEntry("TRANSFER_CLEARING", "300/300/0");
    assertThat(closingOf(D2)).containsEntry("CASH", "0/0/10520");
    assertThat(lateTotals(D1))
        .containsExactly(
            "CASH 500.00 0.00", "DEMAND_DEPOSIT 300.00 500.00", "TRANSFER_CLEARING 0.00 300.00");
    assertThat(hashOf(D0)).isEqualTo(closed);
    assertThat(jdbc.queryForObject("select count(*) from daily_closing_late_entries", Long.class))
        .isEqualTo(3);
  }

  @Test
  void 늦은_거래가_있는_날이_막혔다가_풀려도_한_번만_들어간다() throws Exception {
    commitAfter(() -> closeUntil(D0), () -> at(D0 + "T23:59:59+09:00", () -> deposit(a, "500")));
    at(D1 + "T10:00:00+09:00", () -> deposit(a, "20"));
    Long broken = jdbc.queryForObject("select max(transaction_id) from transactions", Long.class);
    jdbc.update("update gl_entries set amount = 21 where transaction_id = ?", broken);
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);
    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " BLOCKED MISMATCHED_ENTRIES 1 2");

    jdbc.update("update gl_entries set amount = 20 where transaction_id = ?", broken);
    closeUntil(D2);

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 2", D2 + " CLOSED 0 0");
    assertThat(closingOf(D2)).containsEntry("CASH", "0/0/10520");
  }

  @Test
  void 여러_날이_밀려도_바로_다음_마감에_들어간다() throws Exception {
    commitAfter(() -> closeUntil(D0), () -> at(D0 + "T23:59:59+09:00", () -> deposit(a, "500")));

    closeUntil(D5);

    assertThat(closings())
        .hasSize(6)
        .contains(D1 + " CLOSED 0 2")
        .filteredOn(closing -> closing.endsWith(" 0 0"))
        .hasSize(5);
    assertThat(closingOf(D5)).containsEntry("CASH", "0/0/10500");
  }

  @Test
  void 적용_시각_전에_시작해_뒤에_커밋한_거래도_첫_마감에_들어간다() throws Exception {
    commitAfter(
        () -> jdbc.update("update daily_closings set snapshot = pg_current_snapshot()"),
        () -> at(D0 + "T11:59:59+09:00", () -> deposit(a, "500")));

    closeUntil(D0);

    assertThat(closings()).containsExactly(D0 + " CLOSED 0 2");
    assertThat(closingOf(D0)).containsEntry("CASH", "10500/0/10500");
  }

  @Test
  void 늦게_들어온_이자도_세금까지_다음_마감에_들어가고_같은_규칙으로_막는다() throws Exception {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000000"));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, "1000000"));
    commitAfter(() -> closeUntil(D0), () -> at(D0 + "T23:59:59+09:00", this::payLastContract));
    jdbc.update("update gl_entries set amount = 1 where account_code = 'WITHHOLDING_TAX'");
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);
    jdbc.update("update gl_entries set amount = 4620 where account_code = 'WITHHOLDING_TAX'");

    closeUntil(D2);

    // 원금은 두 줄, 이자는 세 줄이다.
    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 5", D2 + " CLOSED 0 0");
    assertThat(lateTotals(D1))
        .contains("WITHHOLDING_TAX 0.00 4620.00", "INTEREST_EXPENSE 30000.00 0.00");
  }

  @Test
  void 늦고_어긋난_거래는_그_거래를_넣을_날을_막는다() throws Exception {
    commitAfter(
        () -> closeUntil(D0),
        () ->
            at(
                D0 + "T23:59:59+09:00",
                () -> {
                  deposit(a, "500");
                  jdbc.update("delete from gl_entries where amount = 500");
                }));

    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D1);

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " BLOCKED MISMATCHED_ENTRIES 1 1");
  }

  @Test
  void 마감할_구간의_시작에서_7일_전까지만_본다() {
    closeUntil(D0);
    at("2026-10-27T00:00:00+09:00", () -> deposit(a, "500"));
    at("2026-10-26T23:59:59.999999+09:00", () -> deposit(a, "7"));

    closeUntil(D1);

    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 2");
    assertThat(closingOf(D1)).containsEntry("CASH", "500/0/10500");
  }

  // 백업에서 복원하면 모든 행이 새 트랜잭션 번호로 다시 쓰인다. 같은 상태를 행을 다시 써서 만든다.
  @Test
  void 복원한_DB에서는_마감한_거래를_다시_더하지_않고_막는다() {
    closeUntil(D0);
    jdbc.update("update ledger_entries set amount = amount");
    jdbc.update("update gl_entries set amount = amount");

    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining("CLOSED_PERIOD_CHANGED");

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " BLOCKED CLOSED_PERIOD_CHANGED 0 0");
  }

  // 번호가 작은 새 DB에서는 모든 기록이 마감 때 본 것으로 보여 합이 맞고, 늦은 거래를 놓친다.
  @Test
  void 번호가_더_작은_DB로_복원해도_막는다() {
    closeUntil(D0);
    jdbc.update("update daily_closings set snapshot = '9000000000:9000000000:'");

    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining("CLOSED_PERIOD_CHANGED");
  }

  @Test
  void 기초잔액만_있는_DB를_복원해도_막는다() {
    // 기초잔액에 이미 들어간 거래로 만든다.
    jdbc.update("update ledger_entries set occurred_at = ?::timestamptz", D0 + "T11:00:00+09:00");
    jdbc.update("update gl_entries set occurred_at = ?::timestamptz", D0 + "T11:00:00+09:00");
    jdbc.update("update transactions set processed_at = ?::timestamptz", D0 + "T11:00:00+09:00");
    jdbc.update("update daily_closings set snapshot = pg_current_snapshot()");
    jdbc.update(
        "update daily_closing_balances set closing_balance = 10000"
            + " where account_code in ('CASH', 'DEMAND_DEPOSIT')");
    jdbc.update("update ledger_entries set amount = amount");

    assertThatThrownBy(() -> closeUntil(D0)).hasMessageContaining("CLOSED_PERIOD_CHANGED");
  }

  /** 만기 배치의 지급 부분만 지금 트랜잭션에서 부른다. 배치는 자기 트랜잭션에서 커밋해 커밋을 늦출 수 없다. */
  private void payLastContract() {
    maturityWriter.write(
        Chunk.of(
            maturityProcessor.process(
                productContractRepository
                    .findAll(Sort.by(Sort.Direction.DESC, "contractId"))
                    .getFirst())));
  }

  /** writes를 커밋하지 않은 채 between을 다른 연결에서 끝낸 뒤 커밋한다. */
  private void commitAfter(Runnable between, Runnable writes) throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      new TransactionTemplate(transactionManager)
          .executeWithoutResult(
              status -> {
                writes.run();
                try {
                  executor.submit(between).get(20, TimeUnit.SECONDS);
                } catch (Exception e) {
                  throw new IllegalStateException(e);
                }
              });
    } finally {
      executor.shutdownNow();
    }
  }

  private List<String> lateTotals(String date) {
    return jdbc.queryForList(
        "select concat_ws(' ', account_code, late_debit_total, late_credit_total)"
            + " from daily_closing_balances join daily_closings using (closing_id)"
            + " where closing_type = 'DAILY' and closing_date = ?::date"
            + " and (late_debit_total <> 0 or late_credit_total <> 0) order by account_code",
        String.class,
        date);
  }

  private String hashOf(String date) {
    return jdbc.queryForObject(
        "select md5(string_agg(c::text || b::text, '|' order by account_code))"
            + " from daily_closings c join daily_closing_balances b using (closing_id)"
            + " where closing_type = 'DAILY' and closing_date = ?::date",
        String.class,
        date);
  }
}
