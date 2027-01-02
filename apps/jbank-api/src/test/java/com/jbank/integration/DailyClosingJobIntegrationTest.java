package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.batch.closing.DailyClosingTasklet;
import com.jbank.testsupport.MutableClock;
import com.jbank.testsupport.Race;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 일마감(REQ-06~11, REQ-20). 기초잔액은 2026-11-02 12:00(한국 시각)에 0원으로 시작한다. */
class DailyClosingJobIntegrationTest extends AbstractAccountingIntegrationTest {

  private static final String D0 = "2026-11-02";
  private static final String D1 = "2026-11-03";
  private static final String D2 = "2026-11-04";

  @Autowired private PlatformTransactionManager transactionManager;

  @Autowired
  @Qualifier("dailyClosingJob")
  private Job dailyClosingJob;

  private Account a;
  private Account b;

  @BeforeEach
  void openBooks() {
    resetBooks(D0 + "T12:00:00+09:00");
    a = saveAccount();
    b = saveAccount();
  }

  @Test
  void 모든_거래가_섞인_날을_계정별로_더하고_잔액을_다음_날로_넘긴다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000000"));
    at(D0 + "T14:00:00+09:00", () -> withdraw(a, "100000"));
    at(D0 + "T15:00:00+09:00", () -> subscribe(a, "300000"));
    at(D0 + "T23:59:59.999999+09:00", () -> transfer(a, b, "50000"));
    at(D1 + "T00:00:00+09:00", () -> apply(b));
    at(D1 + "T10:00:00+09:00", this::payAllMaturities);

    closeUntil(D2);

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 0", D2 + " CLOSED 0 0");
    assertThat(closingOf(D0))
        .isEqualTo(
            Map.of(
                "CASH", "1000000/100000/900000",
                "DEMAND_DEPOSIT", "450000/1000000/550000",
                "TRANSFER_CLEARING", "0/50000/50000",
                "TIME_DEPOSIT", "0/300000/300000"));
    assertThat(closingOf(D1))
        .isEqualTo(
            Map.of(
                "CASH", "0/0/900000",
                "DEMAND_DEPOSIT", "0/357620/907620",
                "TRANSFER_CLEARING", "50000/0/0",
                "TIME_DEPOSIT", "300000/0/0",
                "WITHHOLDING_TAX", "0/1380/1380",
                "INTEREST_EXPENSE", "9000/0/9000"));
    // 거래가 없는 날도 마감하고 잔액은 그대로다.
    assertThat(closingOf(D2))
        .isEqualTo(
            Map.of(
                "CASH", "0/0/900000",
                "DEMAND_DEPOSIT", "0/0/907620",
                "WITHHOLDING_TAX", "0/0/1380",
                "INTEREST_EXPENSE", "0/0/9000"));
  }

  // 운영 컨테이너의 시간대는 UTC다.
  @ParameterizedTest
  @ValueSource(strings = {"UTC", "Asia/Seoul"})
  void 하루는_서버_시간대와_관계없이_한국_시각의_00시에_나뉜다(String zone) {
    at(D0 + "T23:59:59.999999+09:00", () -> deposit(a, "1"));
    at(D1 + "T00:00:00+09:00", () -> deposit(a, "20"));
    at(D1 + "T08:59:00+09:00", () -> deposit(a, "300"));
    at(D2 + "T00:00:00+09:00", () -> deposit(a, "4000"));

    TimeZone original = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone(zone));
    try {
      closeUntil(D1);
    } finally {
      TimeZone.setDefault(original);
    }

    assertThat(closingOf(D0)).containsEntry("CASH", "1/0/1");
    assertThat(closingOf(D1)).containsEntry("CASH", "320/0/321");
  }

  @Test
  void 적용한_날은_적용_시각_뒤의_거래만_마감한다() {
    at(D0 + "T12:00:00+09:00", () -> deposit(a, "500"));

    closeUntil(D0);

    assertThat(closingOf(D0)).containsEntry("CASH", "500/0/500");
    assertThat(
            jdbc.queryForList(
                "select closing_type || ' ' || closing_date from daily_closings order by period_end",
                String.class))
        .containsExactly("OPENING " + D0, "DAILY " + D0);
  }

  @Test
  void 적용_전에_보낸_이체가_적용_뒤에_반영돼도_마감된다() {
    at(D0 + "T12:30:00+09:00", () -> deposit(a, "10000"));
    Long transactionId = transfer(a, b, "4000");
    // 적용 전에 보낸 이체의 상태로 만든다: 기초잔액에 미결제 4,000원이 있고 앞 마감이 그 차변을 봤다.
    jdbc.update(
        "update ledger_entries set occurred_at = ?::timestamptz where transaction_id = ?",
        D0 + "T11:00:00+09:00",
        transactionId);
    jdbc.update(
        "update transactions set processed_at = ?::timestamptz where transaction_id = ?",
        D0 + "T11:00:00+09:00",
        transactionId);
    jdbc.update("update daily_closings set snapshot = pg_current_snapshot()");
    jdbc.update(
        "update daily_closing_balances set closing_balance = case account_code"
            + " when 'TRANSFER_CLEARING' then 4000 when 'DEMAND_DEPOSIT' then -4000 else 0 end");
    at(D0 + "T12:31:00+09:00", () -> apply(b));
    // 스냅샷을 새로 찍으며 입금까지 본 것이 되지 않게, 구간 안의 기록은 시각으로 들어간다.
    closeUntil(D0);

    assertThat(closingOf(D0))
        .isEqualTo(
            Map.of(
                "CASH", "10000/0/10000",
                "DEMAND_DEPOSIT", "0/14000/10000",
                "TRANSFER_CLEARING", "4000/0/0"));
  }

  @ParameterizedTest
  @CsvSource({
    "delete from gl_entries where transaction_id = :tx, MISSING_BANK_ENTRY",
    "delete from ledger_entries where transaction_id = :tx, MISSING_CUSTOMER_ENTRY",
    "update gl_entries set amount = 1 where transaction_id = :tx, DIFFERENT_BANK_ENTRY",
    "update gl_entries set account_code = 'TIME_DEPOSIT' where transaction_id = :tx, DIFFERENT_BANK_ENTRY",
    "update gl_entries set entry_type = 'CREDIT' where transaction_id = :tx, DIFFERENT_BANK_ENTRY",
    "update gl_entries set occurred_at = occurred_at + interval '1 second' where transaction_id = :tx, DIFFERENT_BANK_ENTRY",
    "'insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at) select account_id, transaction_id, entry_type, amount, 0, occurred_at from ledger_entries where transaction_id = :tx', DUPLICATE_CUSTOMER_ENTRY",
    // 은행 쪽 기록이 다음 날에 있으면 두 날의 합이 모두 어긋난다.
    "update gl_entries set occurred_at = occurred_at + interval '1 day' where transaction_id = :tx, MISSING_BANK_ENTRY",
  })
  void 이체가_아닌_거래가_어긋나면_그날을_막는다(String damage, String reason) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    at(D0 + "T14:00:00+09:00", () -> deposit(a, "2000"));
    Long transactionId = lastTransactionId();
    jdbc.update(damage.replace(":tx", transactionId.toString()));

    assertBlocked(transactionId, reason);
  }

  /**
   * 이자 거래는 은행 쪽이 이자비용과 예수금 두 줄이고, 예수금은 지급 기록의 세금과 같아야 한다. 원금 100만 원의 이자는 세전 30,000원, 세금 4,620원이다.
   */
  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "delete from gl_entries where transaction_id = :tx and account_code = 'WITHHOLDING_TAX' | DIFFERENT_WITHHOLDING_TAX",
        "update gl_entries set amount = 4621 where transaction_id = :tx and account_code = 'WITHHOLDING_TAX' | DIFFERENT_WITHHOLDING_TAX",
        "update gl_entries set entry_type = 'DEBIT' where transaction_id = :tx and account_code = 'WITHHOLDING_TAX' | DIFFERENT_WITHHOLDING_TAX",
        "update gl_entries set occurred_at = occurred_at + interval '1 second' where transaction_id = :tx and account_code = 'WITHHOLDING_TAX' | DIFFERENT_WITHHOLDING_TAX",
        // 두 줄을 함께 늘려 차변과 대변이 맞아도 기록의 세금과 다르다.
        "update gl_entries set amount = amount + 1 where transaction_id = :tx | DIFFERENT_WITHHOLDING_TAX",
        "update contract_payouts set income_tax = 4190 where interest_transaction_id = :tx | DIFFERENT_WITHHOLDING_TAX",
        // 기록이 없는 이자는 세금을 떼지 않은 것이므로 예수금 줄이 있으면 안 된다.
        "delete from contract_payouts where interest_transaction_id = :tx | DIFFERENT_WITHHOLDING_TAX",
        "update gl_entries set amount = 25380 where transaction_id = :tx and account_code = 'INTEREST_EXPENSE' | DIFFERENT_BANK_ENTRY",
        "update gl_entries set account_code = 'TIME_DEPOSIT' where transaction_id = :tx and account_code = 'INTEREST_EXPENSE' | DIFFERENT_BANK_ENTRY",
        "delete from gl_entries where transaction_id = :tx and account_code = 'INTEREST_EXPENSE' | MISSING_BANK_ENTRY",
        "delete from ledger_entries where transaction_id = :tx | MISSING_CUSTOMER_ENTRY",
        "insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at) select account_id, transaction_id, entry_type, amount, 0, occurred_at from ledger_entries where transaction_id = :tx | DUPLICATE_CUSTOMER_ENTRY",
      })
  void 이자와_세금이_어긋나면_그날을_막는다(String damage, String reason) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000000"));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, "1000000"));
    at(D0 + "T15:00:00+09:00", this::payAllMaturities);
    Long transactionId = interestTransactionId();
    assertThat(jdbc.update(damage.replace(":tx", transactionId.toString()))).isPositive();

    assertBlocked(transactionId, reason);
  }

  @ParameterizedTest
  @ValueSource(strings = {"DEPOSIT", "MATURITY_PRINCIPAL"})
  void 이자가_아닌_거래에_붙은_예수금_줄을_막는다(String type) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000000"));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, "1000000"));
    at(D0 + "T15:00:00+09:00", this::payAllMaturities);
    Long transactionId =
        jdbc.queryForObject(
            "select transaction_id from transactions where transaction_type = ?", Long.class, type);
    jdbc.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " select transaction_id, 'WITHHOLDING_TAX', 'CREDIT', 10, occurred_at from ledger_entries"
            + " where transaction_id = ?",
        transactionId);

    assertBlocked(transactionId, "DIFFERENT_WITHHOLDING_TAX");
  }

  @Test
  void 지급_기록이_없는_예전_이자와_세금이_0원인_이자는_이자비용_한_줄로_마감된다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1002000"));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, "1000000"));
    at(D0 + "T15:00:00+09:00", this::payAllMaturities);
    makePreviousVersion(interestTransactionId());
    at(D0 + "T16:00:00+09:00", () -> subscribe(a, "2000"));
    at(D0 + "T17:00:00+09:00", this::payAllMaturities);

    closeUntil(D0);

    assertThat(closingOf(D0))
        .containsEntry("INTEREST_EXPENSE", "25440/0/25440")
        .doesNotContainKey("WITHHOLDING_TAX");
  }

  @Test
  void 미지급_원금을_모두_지급하면_보류한_계약의_원금만_남고_다음_날도_마감된다() {
    at(D0 + "T12:30:00+09:00", () -> deposit(a, "3000"));
    Long first = subscribe(a, "1000");
    Long held = subscribe(a, "2000");
    // 예전 만기 배치가 이자만 주고 끝낸 계약 둘이 기초잔액의 미지급금에 있는 상태로 만든다.
    jdbc.update(
        "delete from gl_entries where transaction_id in (select transaction_id from transactions"
            + " where transaction_type = 'SUBSCRIPTION')");
    jdbc.update(
        "delete from ledger_entries where transaction_id in (select transaction_id from transactions"
            + " where transaction_type = 'SUBSCRIPTION')");
    jdbc.update(
        "update transactions set processed_at = ?::timestamptz where transaction_type = 'SUBSCRIPTION'",
        D0 + "T11:00:00+09:00");
    jdbc.update("delete from transactions where idempotency_key = ?", "SUBSCRIBE-" + held);
    leaveUnpaid(first);
    leaveUnpaid(held);
    jdbc.update("update daily_closings set snapshot = pg_current_snapshot()");
    jdbc.update(
        "update daily_closing_balances set closing_balance = 3000"
            + " where account_code in ('UNPAID_PRINCIPAL', 'SUSPENSE')");
    at(D0 + "T13:00:00+09:00", () -> receiveUnpaid(a, first));

    closeUntil(D1);

    assertThat(closingOf(D0)).containsEntry("UNPAID_PRINCIPAL", "1000/0/2000");
    assertThat(closingOf(D1)).containsEntry("UNPAID_PRINCIPAL", "0/0/2000");
  }

  @Test
  void 계정이_늘기_전의_마감에_이어서_새_계정은_0원부터_시작한다() {
    closeUntil(D0);
    // 새 계정이 없던 버전이 마감한 모양
    jdbc.update("delete from daily_closing_balances where account_code = 'WITHHOLDING_TAX'");
    at(D1 + "T13:00:00+09:00", () -> deposit(a, "1000000"));
    at(D1 + "T14:00:00+09:00", () -> subscribe(a, "1000000"));
    at(D1 + "T15:00:00+09:00", this::payAllMaturities);

    // 세금이 움직인 날의 다음 날도 막히지 않는다.
    closeUntil(D2);

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 0", D2 + " CLOSED 0 0");
    assertThat(closingOf(D1)).containsEntry("WITHHOLDING_TAX", "0/4620/4620");
    assertThat(closingOf(D2)).containsEntry("WITHHOLDING_TAX", "0/0/4620");
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "delete from ledger_entries where transaction_id = :tx and entry_type = 'DEBIT' | TRANSFER_WITHOUT_DEBIT",
        "delete from pending_credits where transaction_id = :tx | TRANSFER_WITHOUT_PENDING_CREDIT",
        "update pending_credits set amount = 1 where transaction_id = :tx | TRANSFER_DIFFERENT_AMOUNT",
        "update ledger_entries set amount = 1 where transaction_id = :tx and entry_type = 'CREDIT' | TRANSFER_DIFFERENT_AMOUNT",
        "delete from ledger_entries where transaction_id = :tx and entry_type = 'CREDIT' | TRANSFER_WITHOUT_CREDIT",
        "update pending_credits set applied_at = null where transaction_id = :tx | TRANSFER_CREDIT_NOT_MARKED",
        "insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at) select account_id, transaction_id, entry_type, amount, 0, occurred_at from ledger_entries where transaction_id = :tx and entry_type = 'CREDIT' | TRANSFER_DUPLICATE_ENTRY",
        "insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at) select account_id, transaction_id, entry_type, amount, 0, occurred_at from ledger_entries where transaction_id = :tx and entry_type = 'DEBIT' | TRANSFER_DUPLICATE_ENTRY",
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at) select transaction_id, 'CASH', 'DEBIT', amount, occurred_at from ledger_entries where transaction_id = :tx and entry_type = 'DEBIT' | TRANSFER_HAS_BANK_ENTRY",
      })
  void 이체가_어긋나면_그날을_막는다(String damage, String reason) {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    at(D0 + "T14:00:00+09:00", () -> transfer(a, b, "4000"));
    Long transactionId = lastTransactionId();
    at(D0 + "T14:00:01+09:00", () -> apply(b));
    assertThat(jdbc.update(damage.replace(":tx", transactionId.toString()))).isPositive();

    assertBlocked(transactionId, reason);
  }

  @Test
  void 원장도_입금_대기도_없는_완료된_이체도_찾는다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    at(D0 + "T14:00:00+09:00", () -> transfer(a, b, "4000"));
    Long transactionId = lastTransactionId();
    jdbc.update("delete from ledger_entries where transaction_id = ?", transactionId);

    assertBlocked(transactionId, "TRANSFER_WITHOUT_DEBIT");
  }

  @Test
  void 다음_날_반영한_대변이_틀리면_다음_날만_막는다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    at(D0 + "T23:59:00+09:00", () -> transfer(a, b, "4000"));
    at(D1 + "T00:01:00+09:00", () -> apply(b));
    jdbc.update(
        "update ledger_entries set amount = 3999 where entry_type = 'CREDIT' and account_id = ?",
        b.getAccountId());

    assertThatThrownBy(() -> closeUntil(D2)).hasMessageContaining(D1);

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " BLOCKED MISMATCHED_ENTRIES 1 0");
  }

  @Test
  void 막힌_기록은_남고_고친_뒤에는_그날부터_이어서_마감한다() throws Exception {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    Long transactionId = lastTransactionId();
    at(D1 + "T13:00:00+09:00", () -> deposit(a, "200"));
    jdbc.update("update gl_entries set amount = 999 where transaction_id = ?", transactionId);

    JobParameters parameters = runDate(D1);
    assertThat(run(parameters).getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(closings()).containsExactly(D0 + " BLOCKED MISMATCHED_ENTRIES 1 0");
    Long blockedId = closingId(D0);
    // 막힌 날도 얼마나 다른지 보여준다.
    assertThat(closingOf(D0)).containsEntry("CASH", "999/0/999");

    jdbc.update("update gl_entries set amount = 1000 where transaction_id = ?", transactionId);
    // 실패한 기준일은 같은 인자로 다시 돌릴 수 있다.
    assertThat(run(parameters).getStatus()).isEqualTo(BatchStatus.COMPLETED);

    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 0");
    assertThat(closingId(D0)).isEqualTo(blockedId);
    assertThat(closingOf(D1)).containsEntry("CASH", "200/0/1200");
    assertThat(mismatches()).isEmpty();
    assertThatThrownBy(() -> run(parameters))
        .isInstanceOf(JobInstanceAlreadyCompleteException.class);
  }

  @Test
  void 어긋난_거래는_100건까지_적고_전체_건수를_남긴다() {
    at(
        D0 + "T13:00:00+09:00",
        () -> {
          for (int i = 0; i < 101; i++) {
            deposit(a, "10");
          }
        });
    jdbc.update("delete from gl_entries");

    assertThatThrownBy(() -> closeUntil(D0)).isInstanceOf(IllegalStateException.class);

    assertThat(closings()).containsExactly(D0 + " BLOCKED MISMATCHED_ENTRIES 101 0");
    assertThat(mismatches()).hasSize(100);
  }

  @Test
  void 이미_마감한_날은_다시_돌려도_바뀌지_않는다() {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    closeUntil(D0);
    String before = booksHash();

    closeUntil(D0);

    assertThat(booksHash()).isEqualTo(before);
  }

  @Test
  void 동시에_돌려도_하루에_마감은_하나다() throws Exception {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "1000"));
    Callable<Void> close =
        () -> {
          closeUntil(D2);
          return null;
        };

    Race.run(List.of(close, close, close));

    assertThat(closings())
        .containsExactly(D0 + " CLOSED 0 0", D1 + " CLOSED 0 0", D2 + " CLOSED 0 0");
    assertThat(closingOf(D2)).containsEntry("CASH", "0/0/1000");
  }

  @Test
  void 끝난_지_10분이_안_된_날은_마감하지_않는다() {
    MutableClock clock = new MutableClock();
    DailyClosingTasklet tasklet =
        new DailyClosingTasklet(closingService, LocalDate.parse(D0), clock);
    clock.setKst("2026-11-02T23:00");
    assertThatThrownBy(() -> tasklet.execute(null, null)).hasMessageContaining("아직 마감할 수 없는");
    clock.setKst("2026-11-03T00:09:59");
    assertThatThrownBy(() -> tasklet.execute(null, null)).hasMessageContaining("아직 마감할 수 없는");
    assertThat(closings()).isEmpty();

    clock.advance(Duration.ofSeconds(1));
    tasklet.execute(null, null);

    assertThat(closings()).containsExactly(D0 + " CLOSED 0 0");
  }

  @Test
  void 오늘과_앞날은_배치가_실패하고_기초잔액보다_앞선_날은_할_일_없이_끝난다() throws Exception {
    assertThat(run(runDate(LocalDate.now().plusDays(1).toString())).getStatus())
        .isEqualTo(BatchStatus.FAILED);
    assertThat(run(runDate("2026-11-01")).getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(closings()).isEmpty();
  }

  @Test
  void 마감하는_동안에도_거래가_기다리지_않고_마감한_값도_바뀌지_않는다() throws Exception {
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      // 마감이 거래를 모두 읽은 뒤 금액을 저장하려는 순간에 멈춰 세운다.
      Future<?> closing =
          new TransactionTemplate(transactionManager)
              .execute(
                  status -> {
                    jdbc.execute("lock table daily_closing_balances in share mode");
                    Future<?> started = executor.submit(() -> closeUntil(D0));
                    awaitBlockedBy("daily_closing_balances");
                    assertThatCode(
                            () ->
                                executor
                                    .submit(
                                        () ->
                                            at(
                                                D0 + "T14:00:00+09:00",
                                                () -> {
                                                  deposit(a, "100");
                                                  withdraw(a, "50");
                                                  transfer(a, b, "30");
                                                  apply(b);
                                                }))
                                    .get(2, TimeUnit.SECONDS))
                        .doesNotThrowAnyException();
                    assertThat(started).isNotDone();
                    return started;
                  });
      closing.get(20, TimeUnit.SECONDS);
    } finally {
      executor.shutdownNow();
    }

    // 그날의 시각으로 들어왔어도 마감이 읽은 뒤의 거래는 다음 마감의 늦은 거래다.
    assertThat(closingOf(D0)).containsEntry("CASH", "10000/0/10000");
    closeUntil(D1);
    assertThat(closingOf(D0)).containsEntry("CASH", "10000/0/10000");
    assertThat(closingOf(D1)).containsEntry("CASH", "100/50/10050");
  }

  private void awaitBlockedBy(String table) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    while (!Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists (select 1 from pg_locks where not granted and relation = ?::regclass)",
            Boolean.class,
            table))) {
      assertThat(System.nanoTime()).as("마감이 잠금을 기다려야 한다").isLessThan(deadline);
      Thread.onSpinWait();
    }
  }

  private void assertBlocked(Long transactionId, String reason) {
    assertThatThrownBy(() -> closeUntil(D1)).hasMessageContaining(D0);
    // 막힌 날의 뒤는 마감하지 않는다.
    assertThat(closings()).containsExactly(D0 + " BLOCKED MISMATCHED_ENTRIES 1 0");
    assertThat(mismatches()).containsExactly(transactionId + " " + reason);
  }

  private List<String> mismatches() {
    return jdbc.queryForList(
        "select transaction_id || ' ' || reason from daily_closing_mismatches order by 1",
        String.class);
  }

  private Long interestTransactionId() {
    return jdbc.queryForObject(
        "select max(transaction_id) from transactions where transaction_type = 'INTEREST'",
        Long.class);
  }

  /** 이자를 세금 없이 한 줄로 적고 지급 기록을 남기지 않던 때의 모양으로 바꾼다. */
  private void makePreviousVersion(Long interestTransactionId) {
    jdbc.update(
        "delete from contract_payouts where interest_transaction_id = ?", interestTransactionId);
    jdbc.update(
        "delete from gl_entries where account_code = 'WITHHOLDING_TAX' and transaction_id = ?",
        interestTransactionId);
    jdbc.update(
        "update gl_entries gl set amount = le.amount from ledger_entries le"
            + " where le.transaction_id = gl.transaction_id and gl.transaction_id = ?",
        interestTransactionId);
  }

  private Long lastTransactionId() {
    return jdbc.queryForObject("select max(transaction_id) from transactions", Long.class);
  }

  private Long closingId(String date) {
    return jdbc.queryForObject(
        "select closing_id from daily_closings where closing_type = 'DAILY' and closing_date = ?::date",
        Long.class,
        date);
  }

  private String booksHash() {
    return jdbc.queryForObject(
        "select (select md5(string_agg(c::text, '|' order by closing_id)) from daily_closings c)"
            + " || (select md5(string_agg(b::text, '|' order by closing_id, account_code))"
            + " from daily_closing_balances b)",
        String.class);
  }

  private void payAllMaturities() {
    try {
      payMaturity(
          jdbc.queryForObject("select max(contract_id) from product_contracts", Long.class));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private JobExecution run(JobParameters parameters) throws Exception {
    return jobLauncher.run(dailyClosingJob, parameters);
  }

  // 시험마다 다른 잡 인스턴스가 되게 한다. 한 시험 안의 재실행은 같은 인자를 다시 쓴다.
  private static JobParameters runDate(String date) {
    return new JobParametersBuilder()
        .addString("runDate", date)
        .addLong("test", System.nanoTime())
        .toJobParameters();
  }
}
