package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.scheduled.repository.DueRun;
import com.jbank.scheduled.service.ScheduledTransferExecutor;
import com.jbank.scheduled.service.ScheduledTransferRunner;
import com.jbank.transfer.service.CreditApplier;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** 예정일 실행·재시도·따라잡기를 시계를 고정해 확인한다(REQ-16~18). 주기 실행 없이 실행 서비스를 직접 부른다. */
@ExtendWith(OutputCaptureExtension.class)
class ScheduledTransferWorkerIntegrationTest extends AbstractScheduledTransferTest {

  @Autowired private ScheduledTransferRunner runner;
  @Autowired private ScheduledTransferExecutor executor;
  @Autowired private CreditApplier creditApplier;
  @Autowired private MeterRegistry meterRegistry;

  @AfterEach
  void dropTrigger() {
    jdbcTemplate.execute("drop trigger if exists fail_run on scheduled_transfer_runs");
  }

  @Test
  void 아홉시_전에는_돈이_나가지_않고_아홉시부터_한_번만_나간다() throws Exception {
    Long id = registered(once("30000", "2027-03-03"));
    clock.setKst("2027-03-03T08:59:59");
    runner.runDue();
    assertThat(runs(id)).isEmpty();
    assertThat(balance(from)).isEqualByComparingTo("100000.00");

    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 SUCCEEDED");
    assertThat(status(id)).isEqualTo("COMPLETED");
    assertThat(balance(from)).isEqualByComparingTo("70000.00");

    // 원장 차변과 입금 대기가 함께 남고, 받는 쪽은 기존 입금 반영으로 들어간다(ADR 0012).
    String transaction =
        "(select transaction_id from scheduled_transfer_runs where scheduled_transfer_id = "
            + id
            + ")";
    assertThat(
            count(
                "select count(*) from ledger_entries where entry_type = 'DEBIT' and amount = 30000"
                    + " and transaction_id = "
                    + transaction))
        .isEqualTo(1);
    assertThat(count("select count(*) from pending_credits where transaction_id = " + transaction))
        .isEqualTo(1);
    assertThat(
            count(
                "select count(*) from transactions where memo = '예약 메모' and transaction_id = "
                    + transaction))
        .isEqualTo(1);
    creditApplier.applyForAccount(to.getAccountId());
    assertThat(balance(to)).isEqualByComparingTo("30000.00");
  }

  @Test
  void 매달은_말일에_맞춰_이어지고_종료일을_넘으면_끝난다() throws Exception {
    Map<String, Object> body = monthly("1000", "2027-03-31", 31);
    body.put("endDate", "2027-05-30");
    Long id = registered(body);
    clock.setKst("2027-03-31T09:00");
    runner.runDue();
    assertThat(nextDueDate(id)).isEqualTo("2027-04-30");
    clock.setKst("2027-04-30T09:00");
    runner.runDue();
    assertThat(status(id)).isEqualTo("COMPLETED"); // 다음은 5월 31일이라 종료일을 넘는다
    assertThat(runs(id)).containsExactly("2027-03-31 SUCCEEDED", "2027-04-30 SUCCEEDED");
  }

  @Test
  void 인증을_마친_고액은_인증_대기_없이_바로_나간다() throws Exception {
    fund(from, "20000000");
    var pending = register(once("15000000", "2027-03-03"));
    Long id = data(pending).get("scheduledTransferId").asLong();
    assertThat(verifyOtp(id, data(pending).get("demoOtpCode").asText()).getStatus()).isEqualTo(200);
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 SUCCEEDED");
    assertThat(balance(from)).isEqualByComparingTo("5100000.00");
  }

  @Test
  void 잔액이_부족하면_한_시간_뒤_다시_시도해_성공한다(CapturedOutput output) throws Exception {
    double retried = metric("retrying");
    Long id = registered(once("150000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 RETRYING TXN_001_INSUFFICIENT_BALANCE");
    assertThat(balance(from)).isEqualByComparingTo("100000.00");
    assertThat(metric("retrying")).isEqualTo(retried + 1);

    fund(from, "50000");
    clock.setKst("2027-03-03T09:59:59");
    runner.runDue();
    assertThat(status(id)).isEqualTo("ACTIVE");
    clock.setKst("2027-03-03T10:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 SUCCEEDED");
    assertThat(balance(from)).isEqualByComparingTo("0.00");

    // 어느 예약의 어느 회차가 왜 실패했는지 로그로 찾을 수 있어야 하고, 이름과 계좌번호는 없어야 한다.
    assertThat(output.getAll())
        .contains(
            "scheduledTransferId="
                + id
                + ", dueDate=2027-03-03, status=RETRYING, failureCode=TXN_001_INSUFFICIENT_BALANCE")
        .doesNotContain(from.getAccountNumber(), to.getAccountNumber(), "정민성");
  }

  @Test
  void 밤_열한시에_부족하면_바로_실패하고_다음_달은_그대로다() throws Exception {
    double failed = metric("failed");
    Long id = registered(monthly("150000", "2027-03-03", 3));
    clock.setKst("2027-03-03T22:59");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 RETRYING TXN_001_INSUFFICIENT_BALANCE");
    clock.setKst("2027-03-03T23:59");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 FAILED TXN_001_INSUFFICIENT_BALANCE");
    assertThat(nextDueDate(id)).isEqualTo("2027-04-03");
    assertThat(metric("failed")).isEqualTo(failed + 1);

    fund(from, "50000");
    clock.setKst("2027-04-03T09:00");
    runner.runDue();
    assertThat(runs(id))
        .containsExactly("2027-03-03 FAILED TXN_001_INSUFFICIENT_BALANCE", "2027-04-03 SUCCEEDED");
  }

  @Test
  void 재시도를_기다리다_날짜가_바뀌면_돈이_있어도_실패로_끝낸다() throws Exception {
    Long id = registered(once("150000", "2027-03-05")); // 금요일
    clock.setKst("2027-03-05T10:00");
    runner.runDue();
    fund(from, "100000");
    clock.setKst("2027-03-08T09:10"); // 월요일에 켜졌다
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-05 FAILED TXN_001_INSUFFICIENT_BALANCE");
    assertThat(status(id)).isEqualTo("COMPLETED");
    assertThat(balance(from)).isEqualByComparingTo("200000.00");
  }

  @Test
  void 거래할_수_없는_계좌는_재시도_없이_실패하고_다른_이체는_나간다() throws Exception {
    Long toClosed = registered(monthly("1000", "2027-03-03", 3));
    Account second = fundedAccount(sender, "5000");
    Account other = saveAccount(sender.getCustomerId(), "0.00");
    Map<String, Object> fromSuspended = once("1000", "2027-03-03");
    fromSuspended.put("fromAccountNumber", second.getAccountNumber());
    fromSuspended.put("toAccountNumber", other.getAccountNumber());
    Long suspended = registered(fromSuspended);
    Map<String, Object> normal = once("1000", "2027-03-03");
    normal.put("toAccountNumber", other.getAccountNumber());
    Long healthy = registered(normal);
    changeStatus(to, AccountStatus.CLOSED);
    changeStatus(second, AccountStatus.SUSPENDED);

    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(toClosed))
        .containsExactly("2027-03-03 FAILED TXN_004_COUNTERPARTY_ACCOUNT_INVALID");
    assertThat(nextDueDate(toClosed)).isEqualTo("2027-04-03");
    assertThat(runs(suspended)).containsExactly("2027-03-03 FAILED ACC_009_ACCOUNT_STATUS_INVALID");
    assertThat(runs(healthy)).containsExactly("2027-03-03 SUCCEEDED");
  }

  @Test
  void 이체_뒤_결과를_저장하지_못하면_모두_되돌리고_나중에_다시_실행한다() throws Exception {
    Long id = registered(once("30000", "2027-03-03"));
    failRunsWith("SUCCEEDED");
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 RETRYING COMMON_006_INTERNAL_ERROR");
    assertThat(balance(from)).isEqualByComparingTo("100000.00");
    assertThat(transfersFrom(from)).isZero();

    dropTrigger();
    clock.setKst("2027-03-03T10:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 SUCCEEDED");
    assertThat(balance(from)).isEqualByComparingTo("70000.00");
  }

  @Test
  void 실패도_적지_못하면_예약이_그대로_남아_다음_주기에_실행하고_다른_이체는_나간다() throws Exception {
    Long broken = registered(once("30000", "2027-03-03"));
    Long healthy = registered(once("1000", "2027-03-03"));
    jdbcTemplate.execute(
        "create or replace function fail_run() returns trigger as $$ begin"
            + " raise exception 'test'; end $$ language plpgsql");
    jdbcTemplate.execute(
        "create trigger fail_run before insert or update on scheduled_transfer_runs for each row"
            + " when (new.scheduled_transfer_id = "
            + broken
            + ") execute function fail_run()");
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(broken)).isEmpty();
    assertThat(status(broken)).isEqualTo("ACTIVE");
    assertThat(runs(healthy)).containsExactly("2027-03-03 SUCCEEDED");
    assertThat(balance(from)).isEqualByComparingTo("99000.00");

    dropTrigger();
    runner.runDue();
    assertThat(runs(broken)).containsExactly("2027-03-03 SUCCEEDED");
  }

  @Test
  void 오류를_적기_전에_취소되거나_끝났으면_덮어쓰지_않는다() throws Exception {
    Long cancelled = registered(once("1000", "2027-03-03"));
    Long completed = registered(once("1000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    cancel(cancelled);
    runner.runDue();

    LocalDate dueDate = LocalDate.of(2027, 3, 3);
    assertThat(executor.recordUnexpectedFailure(new DueRun(cancelled, dueDate))).isEmpty();
    assertThat(executor.recordUnexpectedFailure(new DueRun(completed, dueDate))).isEmpty();
    assertThat(status(cancelled)).isEqualTo("CANCELLED");
    assertThat(runs(cancelled)).isEmpty();
    assertThat(runs(completed)).containsExactly("2027-03-03 SUCCEEDED");
  }

  @Test
  void 실행용_키의_거래가_이미_있으면_성공으로_보지_않는다() throws Exception {
    Long id = registered(once("150000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    String key =
        jdbcTemplate.queryForObject(
            "select transaction_key from scheduled_transfer_runs where scheduled_transfer_id = ?",
            String.class,
            id);
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('WITHDRAWAL', ?, 1, ?, 'COMPLETED')",
        from.getAccountId(),
        key);
    fund(from, "100000");
    clock.setKst("2027-03-03T10:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 RETRYING COMMON_006_INTERNAL_ERROR");
    assertThat(balance(from)).isEqualByComparingTo("200000.00");
    // 정상 흐름에서는 생길 수 없는 거래라 공통 불변식 확인 전에 치운다.
    jdbcTemplate.update("delete from transactions where idempotency_key = ?", key);
  }

  @Test
  void 꺼진_동안_밀린_두_달치는_오래된_것부터_한_번씩_실행한다() throws Exception {
    Long id = registered(monthly("10000", "2027-03-05", 5));
    clock.setKst("2027-04-12T08:30");
    runner.runDue();
    assertThat(runs(id)).isEmpty(); // 밀렸어도 09시 전에는 기다린다

    clock.setKst("2027-04-12T09:01");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-05 SUCCEEDED");
    runner.runDue();
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-05 SUCCEEDED", "2027-04-05 SUCCEEDED");
    assertThat(nextDueDate(id)).isEqualTo("2027-05-05");
    assertThat(balance(from)).isEqualByComparingTo("80000.00");
  }

  @Test
  void 밀린_앞_회차가_재시도_중이면_뒤_회차는_기다린다() throws Exception {
    Long id = registered(monthly("150000", "2027-03-05", 5));
    clock.setKst("2027-04-12T09:00");
    runner.runDue();
    clock.setKst("2027-04-12T09:30");
    runner.runDue();
    // 재시도 기준일은 예정일이 아니라 실제 첫 시도일이라 밀린 회차도 그날 안에 다시 시도한다.
    assertThat(runs(id)).containsExactly("2027-03-05 RETRYING TXN_001_INSUFFICIENT_BALANCE");

    fund(from, "200000");
    clock.setKst("2027-04-12T10:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-05 SUCCEEDED");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-05 SUCCEEDED", "2027-04-05 SUCCEEDED");
    assertThat(balance(from)).isEqualByComparingTo("0.00");
  }

  /** 회차를 이 상태로 저장할 때 실패시킨다. 이체를 모두 마친 뒤의 저장 실패를 실제 DB로 만든다. */
  private void failRunsWith(String status) {
    jdbcTemplate.execute(
        "create or replace function fail_run() returns trigger as $$ begin"
            + " raise exception 'test'; end $$ language plpgsql");
    jdbcTemplate.execute(
        "create trigger fail_run before insert or update on scheduled_transfer_runs for each row"
            + " when (new.status = '"
            + status
            + "') execute function fail_run()");
  }

  private long transfersFrom(Account account) {
    return count(
        "select count(*) from transactions where from_account_id = " + account.getAccountId());
  }

  private double metric(String result) {
    return meterRegistry.counter("jbank.scheduled.transfer.runs", "result", result).count();
  }
}
