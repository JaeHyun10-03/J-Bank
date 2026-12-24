package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.scheduled.domain.RunStatus;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import com.jbank.scheduled.repository.DueRun;
import com.jbank.scheduled.service.ScheduledTransferExecutor;
import com.jbank.scheduled.service.ScheduledTransferRunner;
import com.jbank.testsupport.Race;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 예약이체가 겹쳐도 돈이 한 번만 빠지고 한도·해지 규칙이 지켜지는지 실제 PostgreSQL 락으로 확인한다. */
class ScheduledTransferRaceScenarioTest extends AbstractScheduledTransferTest {

  private static final int ROUNDS = 20;
  private static final LocalDate DUE = LocalDate.of(2027, 3, 3);

  @Autowired private ScheduledTransferRunner runner;
  @Autowired private ScheduledTransferExecutor executor;
  @Autowired private PlatformTransactionManager transactionManager;

  @Test
  void 두_서버가_같은_회차를_동시에_실행해도_한_번만_빠진다() throws Exception {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < ROUNDS; i++) {
      ids.add(registered(once("1000", "2027-03-03")));
    }
    clock.setKst("2027-03-03T09:00");
    for (Long id : ids) {
      Callable<Optional<ScheduledTransferRun>> run = () -> executor.execute(new DueRun(id, DUE));
      List<Optional<ScheduledTransferRun>> results = Race.run(List.of(run, run));
      assertThat(results.stream().filter(Optional::isPresent)).hasSize(1);
      assertThat(runs(id)).containsExactly("2027-03-03 SUCCEEDED");
    }
    assertThat(balance(from)).isEqualByComparingTo("80000.00");
  }

  @Test
  void 두_서버의_실행_주기가_겹쳐도_회차마다_한_번만_빠진다() throws Exception {
    for (int i = 0; i < ROUNDS; i++) {
      registered(monthly("1000", "2027-03-03", 3));
    }
    clock.setKst("2027-03-03T09:00");
    Callable<Void> cycle =
        () -> {
          runner.runDue();
          return null;
        };
    Race.run(List.of(cycle, cycle));
    runner.runDue();
    assertThat(balance(from)).isEqualByComparingTo("80000.00");
  }

  @Test
  void 먼저_실행됐으면_취소가_기다렸다가_이후_회차만_멈춘다() throws Exception {
    Long monthly = registered(monthly("1000", "2027-03-03", 3));
    Long once = registered(once("1000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    assertThat(cancelWhileRunning(monthly).getStatus()).isEqualTo(200);
    assertThat(status(monthly)).isEqualTo("CANCELLED");
    assertThat(runs(monthly)).containsExactly("2027-03-03 SUCCEEDED");

    assertError(cancelWhileRunning(once), 409, "TXN_005_TRANSACTION_NOT_PENDING");
    assertThat(status(once)).isEqualTo("COMPLETED");
    assertThat(balance(from)).isEqualByComparingTo("98000.00");
  }

  @Test
  void 먼저_취소됐으면_실행은_기다리지_않고_넘어가_돈이_빠지지_않는다() throws Exception {
    Long id = registered(once("1000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              // 취소가 예약을 바꾸고 아직 커밋하지 않은 순간.
              jdbcTemplate.update(
                  "update scheduled_transfers set status = 'CANCELLED', next_run_at = null"
                      + " where scheduled_transfer_id = ?",
                  id);
              assertThat(
                      CompletableFuture.supplyAsync(() -> executor.execute(new DueRun(id, DUE)))
                          .orTimeout(5, TimeUnit.SECONDS)
                          .join())
                  .isEmpty();
            });
    assertThat(executor.execute(new DueRun(id, DUE))).isEmpty();
    assertThat(runs(id)).isEmpty();
    assertThat(balance(from)).isEqualByComparingTo("100000.00");
  }

  @Test
  void 등록과_해지가_겹쳐도_해지된_계좌에_예약이_남지_않는다() throws Exception {
    for (int i = 0; i < ROUNDS; i++) {
      Account account = saveAccount(sender.getCustomerId(), "0.00");
      Map<String, Object> body = once("1000", "2027-03-03");
      body.put("fromAccountNumber", account.getAccountNumber());
      List<MockHttpServletResponse> results =
          Race.run(List.of(() -> register(body), () -> close(account)));
      assertOneWins(results, 201, "ACC_009_ACCOUNT_STATUS_INVALID");
      // 진행 중 20건 한도에 걸리지 않게 치운다.
      jdbcTemplate.update(
          "update scheduled_transfers set status = 'CANCELLED', next_run_at = null where from_account_id = ?",
          account.getAccountId());
    }
  }

  @Test
  void 인증_확인과_해지가_겹치면_해지가_거절되고_예약이_시작된다() throws Exception {
    for (int i = 0; i < ROUNDS; i++) {
      Account account = saveAccount(sender.getCustomerId(), "0.00");
      Map<String, Object> body = once("10000001", "2027-03-03");
      body.put("fromAccountNumber", account.getAccountNumber());
      var pending = data(register(body));
      Long id = pending.get("scheduledTransferId").asLong();
      List<MockHttpServletResponse> results =
          Race.run(
              List.of(
                  () -> verifyOtp(id, pending.get("demoOtpCode").asText()), () -> close(account)));
      // 만료되지 않은 인증 대기도 진행 중이라 어느 쪽이 먼저여도 해지가 진다.
      assertThat(results.get(0).getStatus()).isEqualTo(200);
      assertError(results.get(1), 409, "ACC_014_SCHEDULED_TRANSFER_EXISTS");
      jdbcTemplate.update(
          "update scheduled_transfers set status = 'CANCELLED', next_run_at = null where from_account_id = ?",
          account.getAccountId());
    }
  }

  @Test
  void 열아홉_건에서_서로_다른_계좌로_동시에_등록해도_스무_건을_넘지_않는다() throws Exception {
    for (int i = 0; i < 19; i++) {
      registered(once("1000", "2027-03-03"));
    }
    List<Callable<MockHttpServletResponse>> tasks = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      Map<String, Object> body = once("1000", "2027-03-03");
      body.put("fromAccountNumber", saveAccount(sender.getCustomerId(), "0.00").getAccountNumber());
      tasks.add(() -> register(body));
    }
    List<MockHttpServletResponse> results = Race.run(tasks);
    assertThat(results.stream().filter(r -> r.getStatus() == 201)).hasSize(1);
    for (MockHttpServletResponse result : results) {
      if (result.getStatus() != 201) {
        assertError(result, 409, "SCH_001_LIMIT_EXCEEDED");
      }
    }
    assertThat(inProgress()).isEqualTo(20);
  }

  @Test
  void 만료_직전의_인증_확인과_새_등록이_겹쳐도_스무_건을_넘지_않는다() throws Exception {
    var pending = data(register(once("10000001", "2027-03-03")));
    Long id = pending.get("scheduledTransferId").asLong();
    for (int i = 0; i < 19; i++) {
      registered(once("1000", "2027-03-03"));
    }
    clock.advance(Duration.ofMinutes(3).minusSeconds(1));
    List<MockHttpServletResponse> results =
        Race.run(
            List.of(
                () -> verifyOtp(id, pending.get("demoOtpCode").asText()),
                () -> register(once("1000", "2027-03-03")),
                () -> {
                  clock.advance(Duration.ofSeconds(1));
                  return null;
                }));
    // 인증이 됐으면 새 등록은 한도에 걸리고, 만료됐으면 새 등록이 그 자리를 쓴다.
    assertThat(results.get(0).getStatus()).isIn(200, 410);
    assertThat(results.get(1).getStatus()).isIn(201, 409);
    assertThat(inProgress()).isLessThanOrEqualTo(20);
  }

  @Test
  void 같은_키로_동시에_등록해도_예약은_하나다() throws Exception {
    String key = UUID.randomUUID().toString();
    Callable<MockHttpServletResponse> task = () -> register(once("1000", "2027-03-03"), key);
    List<MockHttpServletResponse> results = Race.run(List.of(task, task, task, task, task));
    for (MockHttpServletResponse result : results) {
      assertThat(result.getStatus()).isEqualTo(201);
      assertThat(data(result).get("scheduledTransferId"))
          .isEqualTo(data(results.get(0)).get("scheduledTransferId"));
    }
    assertThat(inProgress()).isEqualTo(1);
  }

  @Test
  void 틀린_번호가_동시에_20건_와도_비교는_다섯_번까지다() throws Exception {
    var pending = data(register(once("10000001", "2027-03-03")));
    Long id = pending.get("scheduledTransferId").asLong();
    String otpCode = pending.get("demoOtpCode").asText();
    List<Callable<MockHttpServletResponse>> tasks = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      tasks.add(() -> verifyOtp(id, wrong(otpCode)));
    }
    List<MockHttpServletResponse> results = Race.run(tasks);
    int compared = 0;
    for (MockHttpServletResponse result : results) {
      if (errorCode(result).equals("AUTH_004_OTP_MISMATCH")) {
        compared++;
      } else {
        assertThat(result.getStatus()).isIn(409, 410);
      }
    }
    assertThat(compared).isEqualTo(5);
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertError(verifyOtp(id, otpCode), 409, "TXN_005_TRANSACTION_NOT_PENDING");
  }

  /** 실행이 커밋되기 전에 취소를 보내, 취소가 락을 기다리는 것을 확인한 뒤 실행을 커밋한다. */
  private MockHttpServletResponse cancelWhileRunning(Long id) {
    CompletableFuture<MockHttpServletResponse> cancelling =
        new TransactionTemplate(transactionManager)
            .execute(
                status -> {
                  assertThat(executor.execute(new DueRun(id, DUE)).orElseThrow().getStatus())
                      .isEqualTo(RunStatus.SUCCEEDED);
                  CompletableFuture<MockHttpServletResponse> future =
                      CompletableFuture.supplyAsync(
                          () -> {
                            try {
                              return cancel(id);
                            } catch (Exception e) {
                              throw new IllegalStateException(e);
                            }
                          });
                  Awaitility.await()
                      .atMost(Duration.ofSeconds(10))
                      .until(
                          () ->
                              count(
                                      "select count(*) from pg_stat_activity where wait_event_type = 'Lock'"
                                          + " and query like '%scheduled_transfers%for no key update%'")
                                  > 0);
                  return future;
                });
    return cancelling.orTimeout(10, TimeUnit.SECONDS).join();
  }

  private void assertOneWins(
      List<MockHttpServletResponse> results, int registeredStatus, String registerError)
      throws Exception {
    if (results.get(0).getStatus() == registeredStatus) {
      assertError(results.get(1), 409, "ACC_014_SCHEDULED_TRANSFER_EXISTS");
    } else {
      assertError(results.get(0), 409, registerError);
      assertThat(results.get(1).getStatus()).isEqualTo(200);
    }
  }

  private long inProgress() {
    return count(
        "select count(*) from scheduled_transfers where customer_id = "
            + sender.getCustomerId()
            + " and (status = 'ACTIVE' or (status = 'PENDING_OTP' and otp_expires_at > '"
            + clock.instant()
            + "'))");
  }
}
