package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.KycGrade;
import com.jbank.scheduled.service.ScheduledTransferRunner;
import com.jbank.scheduled.service.ScheduledTransferService;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 예약이체 목록·결과 조회·취소와 출금 계좌 해지 거절을 확인한다(REQ-19·20). */
class ScheduledTransferServiceIntegrationTest extends AbstractScheduledTransferTest {

  @Autowired private ScheduledTransferRunner runner;
  @Autowired private ScheduledTransferService service;
  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void 목록은_최신순이고_인증하지_않고_끝난_예약은_나오지_않는다() throws Exception {
    Long active = registered(once("1000", "2027-03-03"));
    Long cancelled = registered(once("1000", "2027-03-03"));
    cancel(cancelled);
    Long expired = registered(once("10000001", "2027-03-03"));
    Long pendingCancelled = registered(once("10000001", "2027-03-03"));
    cancel(pendingCancelled);
    clock.advance(Duration.ofMinutes(3));
    assertThat(ids(list())).containsExactly(cancelled, active).doesNotContain(expired);
    runner.cancelExpiredOtp();
    assertThat(ids(list())).containsExactly(cancelled, active);

    Long waiting = registered(once("10000001", "2027-03-03"));
    JsonNode list = list();
    assertThat(ids(list)).containsExactly(waiting, cancelled, active);
    assertThat(list.get(0).get("status").asText()).isEqualTo("PENDING_OTP");
    assertThat(list.get(1).get("status").asText()).isEqualTo("CANCELLED");
    // 인증번호는 처음 등록한 응답에만 있다.
    assertThat(list.toString()).doesNotContain("demoOtpCode");
  }

  @Test
  void 결과는_예정일과_실제_실행_시각과_실패_이유를_준다() throws Exception {
    Long id = registered(monthly("60000", "2027-03-03", 3));
    clock.setKst("2027-03-04T09:30"); // 하루 늦게 켜졌다
    runner.runDue();
    clock.setKst("2027-04-03T23:30"); // 잔액이 모자라고 재시도할 시간이 없다
    runner.runDue();

    JsonNode runs = data(send(get(PATH + "/" + id + "/runs"))).get("content");
    assertThat(runs).hasSize(2);
    assertThat(runs.get(0).get("dueDate").asText()).isEqualTo("2027-04-03");
    assertThat(runs.get(0).get("status").asText()).isEqualTo("FAILED");
    assertThat(runs.get(0).get("failureCode").asText()).isEqualTo("TXN_001_INSUFFICIENT_BALANCE");
    assertThat(runs.get(0).get("transactionId").isNull()).isTrue();
    assertThat(runs.get(1).get("dueDate").asText()).isEqualTo("2027-03-03");
    assertThat(runs.get(1).get("attemptedAt").asText()).isEqualTo("2027-03-04T00:30:00Z");
    assertThat(runs.get(1).get("status").asText()).isEqualTo("SUCCEEDED");
    assertThat(runs.get(1).get("transactionId").asText()).isNotBlank();

    JsonNode detail = data(send(get(PATH + "/" + id)));
    assertThat(detail.get("nextDueDate").asText()).isEqualTo("2027-05-03");
    assertThat(detail.get("lastRun").get("dueDate").asText()).isEqualTo("2027-04-03");
    assertThat(list().get(0).get("lastRun")).isEqualTo(detail.get("lastRun"));

    // 실행용 거래 키를 알면 고객이 같은 키로 먼저 거래를 만들 수 있다.
    String key =
        jdbcTemplate.queryForObject(
            "select transaction_key from scheduled_transfer_runs where scheduled_transfer_id = ? limit 1",
            String.class,
            id);
    assertThat(runs.toString() + detail).doesNotContain(key);
  }

  @Test
  void 남의_예약과_없는_예약은_똑같이_404다() throws Exception {
    Long id = registered(once("10000001", "2027-03-03"));
    session = loginCustomer(saveCustomer(KycGrade.GENERAL));
    for (Long target : List.of(id, 999_999_999L)) {
      String path = PATH + "/" + target;
      List<MockHttpServletRequestBuilder> requests =
          List.of(
              get(path),
              get(path + "/runs"),
              post(path + "/cancel"),
              post(path + "/otp-verifications").content(json(Map.of("otpCode", "123456"))));
      for (MockHttpServletRequestBuilder request : requests) {
        assertError(send(request), 404, "COMMON_004_NOT_FOUND");
      }
    }
    assertThat(list()).isEmpty();
    assertThat(status(id)).isEqualTo("PENDING_OTP");
  }

  @Test
  void 취소하면_실행되지_않고_다시_취소해도_성공이며_끝난_예약은_409다() throws Exception {
    Long cancelled = registered(once("1000", "2027-03-03"));
    Long completed = registered(once("1000", "2027-03-03"));
    MockHttpServletResponse response = cancel(cancelled);
    assertThat(data(response).get("status").asText()).isEqualTo("CANCELLED");
    assertThat(data(response).get("nextRunAt").isNull()).isTrue();
    assertThat(cancel(cancelled).getStatus()).isEqualTo(200);

    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(cancelled)).isEmpty();
    assertThat(status(completed)).isEqualTo("COMPLETED");
    assertError(cancel(completed), 409, "TXN_005_TRANSACTION_NOT_PENDING");
    assertThat(balance(from)).isEqualByComparingTo("99000.00");
  }

  @Test
  void 재시도를_기다리는_예약을_취소하면_그_회차도_취소로_남는다() throws Exception {
    Long id = registered(once("200000", "2027-03-03"));
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 RETRYING TXN_001_INSUFFICIENT_BALANCE");

    assertThat(cancel(id).getStatus()).isEqualTo(200);
    fund(from, "200000");
    clock.setKst("2027-03-03T11:00");
    runner.runDue();
    assertThat(runs(id)).containsExactly("2027-03-03 CANCELLED TXN_001_INSUFFICIENT_BALANCE");
    assertThat(balance(from)).isEqualByComparingTo("300000.00");
  }

  @Test
  void 출금_계좌는_취소한_뒤에_해지되고_받는_계좌는_바로_해지된다() throws Exception {
    Account empty = saveAccount(sender.getCustomerId(), "0.00");
    Account mine = saveAccount(sender.getCustomerId(), "0.00");
    Map<String, Object> body = monthly("1000", "2027-03-03", 3);
    body.put("fromAccountNumber", empty.getAccountNumber());
    body.put("toAccountNumber", mine.getAccountNumber());
    Long id = registered(body);

    assertError(close(empty), 409, "ACC_014_SCHEDULED_TRANSFER_EXISTS");
    assertThat(close(mine).getStatus()).isEqualTo(200);
    cancel(id);
    assertThat(close(empty).getStatus()).isEqualTo(200);
  }

  @Test
  void 목록의_SQL_수는_건수와_상관없이_같다() throws Exception {
    registered(monthly("1000", "2027-03-03", 3));
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    long one = sqlCount();
    clock.setKst(NOW);
    for (int i = 0; i < 9; i++) {
      Account other = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0.00");
      Map<String, Object> body = monthly("1000", "2027-03-03", 3);
      body.put("toAccountNumber", other.getAccountNumber());
      registered(body);
    }
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    assertThat(sqlCount()).isEqualTo(one);
  }

  // 전체 건수 쿼리는 첫 페이지가 다 차지 않으면 생략된다. 두 번 모두 덜 차는 크기로 잰다.
  private long sqlCount() {
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    statistics.clear();
    service.list(sender.getCustomerId(), PageRequest.of(0, 50));
    long count = statistics.getPrepareStatementCount();
    statistics.setStatisticsEnabled(false);
    return count;
  }

  private JsonNode list() throws Exception {
    return data(send(get(PATH))).get("content");
  }

  private static List<Long> ids(JsonNode list) {
    List<Long> ids = new ArrayList<>();
    list.forEach(item -> ids.add(item.get("scheduledTransferId").asLong()));
    return ids;
  }
}
