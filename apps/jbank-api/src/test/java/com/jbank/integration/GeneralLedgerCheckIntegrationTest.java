package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.support.reconciliation.domain.GeneralLedgerCheck;
import com.jbank.support.reconciliation.domain.ReconciliationRun;
import com.jbank.support.reconciliation.repository.ReconciliationRunRepository;
import java.math.BigDecimal;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/** 원장 대사가 은행 쪽 기록과 마감까지 맞춰 보는지(REQ-12). */
class GeneralLedgerCheckIntegrationTest extends AbstractAccountingIntegrationTest {

  private static final String D0 = "2026-11-02";

  @Autowired private ReconciliationRunRepository runs;

  @Autowired
  @Qualifier("ledgerReconciliationJob")
  private Job ledgerReconciliationJob;

  private Account a;
  private Account b;

  @BeforeEach
  void openBooks() {
    resetBooks(D0 + "T12:00:00+09:00");
    jdbc.execute("truncate reconciliation_runs cascade");
    // 앞 시험의 거래를 지웠으므로 그 계좌들의 잔액도 원장에 맞춘다.
    jdbc.update("update accounts set current_balance_cache = 0");
    a = saveAccount();
    b = saveAccount();
    at(D0 + "T13:00:00+09:00", () -> deposit(a, "10000"));
    at(D0 + "T14:00:00+09:00", () -> subscribe(a, "4000"));
    at(D0 + "T15:00:00+09:00", () -> transfer(a, b, "1000"));
  }

  @Test
  void 정상_장부는_마감_전에도_뒤에도_문제가_없다() throws Exception {
    GeneralLedgerCheck before = reconcile();
    assertAmounts(before, "15000", "15000", "4000", "4000", "0", "0");
    assertThat(lastRun().hasProblem()).isFalse();

    closeUntil(D0);

    assertAmounts(reconcile(), "15000", "15000", "4000", "4000", "5000", "5000");
    assertThat(lastRun().hasProblem()).isFalse();
  }

  @Test
  void 중도해지와_해지된_계좌의_만기_지급_뒤에도_정기예금과_계약의_합이_같다() throws Exception {
    at(D0 + "T16:00:00+09:00", () -> terminate(a, subscribe(a, "1000"), "1000"));
    Long contractId = subscribe(a, "2000");
    jdbc.update(
        "update product_contracts set maturity_at = now() - interval '1 day' where contract_id = ?",
        contractId);
    jdbc.update("update accounts set status = 'CLOSED' where account_id = ?", a.getAccountId());
    jdbc.update(
        "update accounts set customer_id = ? where account_id = ?",
        a.getCustomerId(),
        b.getAccountId());
    payoutService.receiveUnpaid(contractId, b.getAccountNumber(), key(), a.getCustomerId());

    GeneralLedgerCheck check = reconcile();

    assertThat(check.timeDepositBalance()).isEqualByComparingTo("4000");
    assertThat(check.timeDepositMatched()).isTrue();
    assertThat(lastRun().hasProblem()).isFalse();
  }

  @Test
  void 은행_쪽_기록이_빠진_거래를_찾는다() throws Exception {
    jdbc.update("delete from gl_entries where account_code = 'CASH'");

    GeneralLedgerCheck check = reconcile();

    assertAmounts(check, "5000", "15000", "4000", "4000", "0", "0");
    assertThat(check.balanced()).isFalse();
    assertThat(lastRun().hasProblem()).isTrue();
  }

  @Test
  void 정기예금과_계약의_합이_다르면_찾는다() throws Exception {
    jdbc.update("update product_contracts set subscription_amount = 3999");

    GeneralLedgerCheck check = reconcile();

    assertAmounts(check, "15000", "15000", "4000", "3999", "0", "0");
    assertThat(check.timeDepositMatched()).isFalse();
    assertThat(lastRun().hasProblem()).isTrue();
  }

  @Test
  void 다음_마감에_들어갈_늦은_거래는_문제가_아니라_건수로_적는다() throws Exception {
    closeUntil(D0);
    at(D0 + "T23:00:00+09:00", () -> deposit(a, "50"));

    GeneralLedgerCheck check = reconcile();

    assertAmounts(check, "15050", "15050", "4000", "4000", "5000", "5000");
    assertThat(check.pendingLateEntryCount()).isEqualTo(1);
    assertThat(lastRun().hasProblem()).isFalse();
  }

  // 마감이 찾지 않는 오래된 시각이라 그대로 두면 아무도 모른다.
  @Test
  void 일주일보다_오래된_시각으로_들어온_거래를_찾는다() throws Exception {
    closeUntil(D0);
    at("2026-10-01T00:00:00+09:00", () -> deposit(a, "50"));

    GeneralLedgerCheck check = reconcile();

    assertAmounts(check, "15050", "15050", "4000", "4000", "5000", "5050");
    assertThat(check.pendingLateEntryCount()).isZero();
    assertThat(check.closedDepositMatched()).isFalse();
    assertThat(lastRun().hasProblem()).isTrue();
  }

  @Test
  void 거래가_도는_중에_대사해도_오탐하지_않는다() throws Exception {
    AtomicBoolean done = new AtomicBoolean();
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<Integer> traffic =
          executor.submit(
              () -> {
                int count = 0;
                while (!done.get()) {
                  deposit(a, "10");
                  subscribe(a, "3");
                  transfer(a, b, "2");
                  apply(b);
                  count++;
                }
                return count;
              });
      for (int i = 0; i < 10; i++) {
        reconcile();
        assertThat(lastRun().hasProblem()).isFalse();
      }
      done.set(true);
      assertThat(traffic.get()).isPositive();
    } finally {
      done.set(true);
      executor.shutdown();
    }
  }

  @Test
  void 검사하지_않던_때의_결과는_비어_있고_문제로_보지_않는다() {
    jdbc.update(
        "insert into reconciliation_runs (finished_at, checked_accounts, mismatched_accounts,"
            + " transfer_debit_total, transfer_credit_total, unapplied_credit_total, transfer_balanced,"
            + " stale_credit_count) values (now(), 1, 0, 0, 0, 0, true, 0)");

    assertThat(lastRun().getGeneralLedger()).isNull();
    assertThat(lastRun().hasProblem()).isFalse();
  }

  private GeneralLedgerCheck reconcile() throws Exception {
    assertThat(jobLauncher.run(ledgerReconciliationJob, new JobParameters()).getStatus())
        .isEqualTo(BatchStatus.COMPLETED);
    return lastRun().getGeneralLedger();
  }

  private ReconciliationRun lastRun() {
    return runs.findFirstByOrderByRunIdDesc().orElseThrow();
  }

  private static void assertAmounts(GeneralLedgerCheck check, String... expected) {
    assertThat(
            new BigDecimal[] {
              check.debitTotal(),
              check.creditTotal(),
              check.timeDepositBalance(),
              check.activeContractTotal(),
              check.closedDepositBalance(),
              check.closedLedgerTotal()
            })
        .usingElementComparator(BigDecimal::compareTo)
        .containsExactly(
            java.util.Arrays.stream(expected).map(BigDecimal::new).toArray(BigDecimal[]::new));
  }
}
