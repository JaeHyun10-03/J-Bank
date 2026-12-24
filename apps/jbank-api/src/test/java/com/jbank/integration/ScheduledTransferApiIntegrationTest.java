package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.customer.domain.KycGrade;
import com.jbank.scheduled.service.ScheduledTransferRunner;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;

/** 예약이체 등록의 입력·한도·멱등성과 고액 인증을 실제 API로 확인한다(REQ-15). */
class ScheduledTransferApiIntegrationTest extends AbstractScheduledTransferTest {

  private static final String TEN_MILLION = "10000000.00";
  private static final String OVER_TEN_MILLION = "10000000.01";

  @Autowired private ScheduledTransferRunner runner;

  @Test
  void 한_번과_매달_예약을_등록하고_잔액은_묶지_않는다() throws Exception {
    // 잔액보다 큰 금액도 등록된다. 잔액은 실행할 때 본다.
    MockHttpServletResponse once = register(once("500000.00", "2027-03-03"));
    assertThat(once.getStatus()).isEqualTo(201);
    JsonNode data = data(once);
    assertThat(data.get("status").asText()).isEqualTo("ACTIVE");
    assertThat(data.get("nextDueDate").asText()).isEqualTo("2027-03-03");
    assertThat(data.get("nextRunAt").asText()).isEqualTo("2027-03-03T00:00:00Z");
    assertThat(data.get("recipientName").asText()).isEqualTo("정민성");
    assertThat(data.get("fromAccountNumber").asText()).isEqualTo(from.getAccountNumber());
    assertThat(data.get("toAccountNumber").asText()).isEqualTo(to.getAccountNumber());
    assertThat(data.get("lastRun").isNull()).isTrue();
    assertThat(data.has("demoOtpCode")).isFalse();

    Map<String, Object> monthly = monthly("1000", "2027-03-03", 31);
    monthly.put("endDate", "2027-12-31");
    JsonNode repeated = data(register(monthly));
    assertThat(repeated.get("nextDueDate").asText()).isEqualTo("2027-03-31");
    assertThat(repeated.get("endDate").asText()).isEqualTo("2027-12-31");
    assertThat(balance(from)).isEqualByComparingTo("100000.00");
  }

  @Test
  void 잘못된_입력은_400이고_아무것도_만들지_않는다() throws Exception {
    Map<String, Consumer<Map<String, Object>>> changes = new LinkedHashMap<>();
    changes.put("오늘", b -> b.put("startDate", "2027-03-02"));
    changes.put("1년 초과", b -> b.put("startDate", "2028-03-03"));
    changes.put("없는 날짜", b -> b.put("startDate", "2027-02-30"));
    changes.put("날짜 없음", b -> b.remove("startDate"));
    changes.put("0원", b -> b.put("amount", "0"));
    changes.put("음수", b -> b.put("amount", "-1"));
    changes.put("소수 셋째 자리", b -> b.put("amount", "1.001"));
    changes.put("너무 큰 금액", b -> b.put("amount", "1" + "0".repeat(17)));
    changes.put("없는 반복 종류", b -> b.put("repeatType", "WEEKLY"));
    changes.put("한 번에 지정일", b -> b.put("dayOfMonth", 5));
    changes.put("한 번에 종료일", b -> b.put("endDate", "2027-05-01"));
    changes.put("매달인데 지정일 없음", b -> b.put("repeatType", "MONTHLY"));
    changes.put(
        "매달 32일",
        b -> {
          b.put("repeatType", "MONTHLY");
          b.put("dayOfMonth", 32);
        });
    changes.put(
        "첫 실행일보다 빠른 종료일",
        b -> {
          b.put("repeatType", "MONTHLY");
          b.put("dayOfMonth", 20);
          b.put("endDate", "2027-03-19");
        });
    changes.put("긴 메모", b -> b.put("memo", "가".repeat(201)));

    for (Map.Entry<String, Consumer<Map<String, Object>>> change : changes.entrySet()) {
      Map<String, Object> body = once("1000", "2027-03-03");
      change.getValue().accept(body);
      MockHttpServletResponse response = register(body);
      assertThat(response.getStatus()).as(change.getKey()).isEqualTo(400);
      assertThat(errorCode(response)).as(change.getKey()).isEqualTo("COMMON_001_VALIDATION_FAILED");
    }

    Map<String, Object> same = once("1000", "2027-03-03");
    same.put("toAccountNumber", from.getAccountNumber());
    assertError(register(same), 400, "TXN_002_SAME_ACCOUNT_TRANSFER");
    assertError(
        register(once("1000", "2027-03-03"), "SUBSCRIBE-3"), 400, "COMMON_001_VALIDATION_FAILED");
    assertThat(
            send(post(PATH)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .content("{\"amount\":"))
                .getStatus())
        .isEqualTo(400);
    assertThat(mine()).isZero();
  }

  @Test
  void 거래할_수_없는_계좌로는_등록되지_않는다() throws Exception {
    Account others = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0.00");
    Map<String, Object> notMine = once("1000", "2027-03-03");
    notMine.put("fromAccountNumber", others.getAccountNumber());
    assertError(register(notMine), 403, "COMMON_003_FORBIDDEN");

    Map<String, Object> missingFrom = once("1000", "2027-03-03");
    missingFrom.put("fromAccountNumber", "999-000000-0");
    assertError(register(missingFrom), 404, "COMMON_004_NOT_FOUND");
    Map<String, Object> missingTo = once("1000", "2027-03-03");
    missingTo.put("toAccountNumber", "999-000000-0");
    assertError(register(missingTo), 404, "TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND");

    changeStatus(to, AccountStatus.SUSPENDED);
    assertError(register(once("1000", "2027-03-03")), 409, "TXN_004_COUNTERPARTY_ACCOUNT_INVALID");
    changeStatus(to, AccountStatus.ACTIVE);
    changeStatus(from, AccountStatus.SUSPENDED);
    assertError(register(once("1000", "2027-03-03")), 409, "ACC_009_ACCOUNT_STATUS_INVALID");
    assertThat(mine()).isZero();
  }

  @Test
  void 스무_건까지_등록되고_취소하면_다시_등록할_수_있다() throws Exception {
    Long first = registered(once("1000", "2027-03-03"));
    for (int i = 1; i < 20; i++) {
      registered(once("1000", "2027-03-03"));
    }
    assertError(register(once("1000", "2027-03-03")), 409, "SCH_001_LIMIT_EXCEEDED");
    assertThat(mine()).isEqualTo(20);

    assertThat(cancel(first).getStatus()).isEqualTo(200);
    assertThat(register(once("1000", "2027-03-03")).getStatus()).isEqualTo(201);
  }

  @Test
  void 같은_키로_다시_보내면_처음_예약을_주고_조회_횟수에_넣지_않는다() throws Exception {
    String key = UUID.randomUUID().toString();
    MockHttpServletResponse first = register(once(OVER_TEN_MILLION, "2027-03-03"), key);
    assertThat(first.getStatus()).isEqualTo(202);
    assertThat(data(first).get("demoOtpCode").asText()).matches("\\d{6}");
    for (int i = 0; i < 35; i++) {
      MockHttpServletResponse again = register(once(OVER_TEN_MILLION, "2027-03-03"), key);
      assertThat(again.getStatus()).isEqualTo(202);
      assertThat(data(again).get("scheduledTransferId"))
          .isEqualTo(data(first).get("scheduledTransferId"));
      // 다시 보냈다고 새 번호를 만들면 먼저 받은 번호가 틀린 번호가 된다.
      assertThat(data(again).has("demoOtpCode")).isFalse();
    }
    assertThat(mine()).isEqualTo(1);
    assertThat(verifyOtp(id(first), otp(first)).getStatus()).isEqualTo(200);

    // 키는 고객마다 따로다. 다른 고객이 같은 키를 써도 남의 예약이 나오지 않는다.
    Account others = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0.00");
    session = loginCustomer(customerRepository.findById(others.getCustomerId()).orElseThrow());
    Map<String, Object> body = once("1000", "2027-03-03");
    body.put("fromAccountNumber", others.getAccountNumber());
    assertThat(data(register(body, key)).get("scheduledTransferId"))
        .isNotEqualTo(data(first).get("scheduledTransferId"));
  }

  @Test
  void 예금주_조회와_예약_등록을_합쳐_30회를_넘으면_429다() throws Exception {
    Map<String, Object> missing = once("1000", "2027-03-03");
    missing.put("toAccountNumber", "999-000000-0");
    for (int i = 0; i < 10; i++) {
      assertThat(lookup().getStatus()).isEqualTo(200);
      assertThat(register(once("1000", "2027-03-03")).getStatus()).isEqualTo(201);
      assertThat(register(missing).getStatus()).isEqualTo(404);
    }
    assertError(register(once("1000", "2027-03-03")), 429, "COMMON_008_TOO_MANY_REQUESTS");
    assertError(lookup(), 429, "COMMON_008_TOO_MANY_REQUESTS");
    assertThat(mine()).isEqualTo(10);
  }

  @Test
  void 천만원까지는_바로_시작하고_넘으면_인증해야_시작한다() throws Exception {
    assertThat(register(once(TEN_MILLION, "2027-03-03")).getStatus()).isEqualTo(201);

    MockHttpServletResponse pending = register(once(OVER_TEN_MILLION, "2027-03-03"));
    assertThat(pending.getStatus()).isEqualTo(202);
    assertThat(data(pending).get("status").asText()).isEqualTo("PENDING_OTP");
    assertThat(data(pending).get("otpExpiresAt").asText()).isEqualTo("2027-03-02T01:03:00Z");
    assertThat(data(pending).get("nextRunAt").isNull()).isTrue();
    Long id = id(pending);

    // 예정일이 지나도 인증 전에는 실행되지 않는다.
    clock.setKst("2027-03-03T10:00");
    runner.runDue();
    assertThat(runs(id)).isEmpty();

    clock.setKst(NOW);
    assertError(verifyOtp(id, wrong(otp(pending))), 400, "AUTH_004_OTP_MISMATCH");
    MockHttpServletResponse verified = verifyOtp(id, otp(pending));
    assertThat(verified.getStatus()).isEqualTo(200);
    assertThat(data(verified).get("status").asText()).isEqualTo("ACTIVE");
    assertThat(data(verified).get("nextRunAt").asText()).isEqualTo("2027-03-03T00:00:00Z");
    assertError(verifyOtp(id, otp(pending)), 409, "TXN_005_TRANSACTION_NOT_PENDING");
  }

  @Test
  void 인증하는_사이_출금_계좌가_정지되면_시작하지_않는다() throws Exception {
    MockHttpServletResponse pending = register(once(OVER_TEN_MILLION, "2027-03-03"));
    changeStatus(from, AccountStatus.SUSPENDED);

    assertError(verifyOtp(id(pending), otp(pending)), 409, "ACC_009_ACCOUNT_STATUS_INVALID");
    assertThat(status(id(pending))).isEqualTo("PENDING_OTP");
  }

  @Test
  void SQL_문자열은_메모면_글자_그대로_저장되고_계좌번호면_찾지_못한다() throws Exception {
    String injection = "'; update accounts set current_balance_cache = 0; --";
    Map<String, Object> memo = once("1000", "2027-03-03");
    memo.put("memo", injection);
    Long id = registered(memo);
    assertThat(
            jdbcTemplate.queryForObject(
                "select memo from scheduled_transfers where scheduled_transfer_id = ?",
                String.class,
                id))
        .isEqualTo(injection);

    for (String field : List.of("fromAccountNumber", "toAccountNumber")) {
      Map<String, Object> body = once("1000", "2027-03-03");
      body.put(field, "' or '1'='1");
      assertThat(register(body).getStatus()).as(field).isIn(400, 404);
    }
    assertThat(mine()).isEqualTo(1);
    assertThat(balance(from)).isEqualByComparingTo("100000.00");
  }

  @Test
  void 다섯_번_틀리면_취소되고_맞는_번호도_거절한다() throws Exception {
    MockHttpServletResponse pending = register(once(OVER_TEN_MILLION, "2027-03-03"));
    Long id = id(pending);
    for (int i = 0; i < 5; i++) {
      assertError(verifyOtp(id, wrong(otp(pending))), 400, "AUTH_004_OTP_MISMATCH");
    }
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertError(verifyOtp(id, otp(pending)), 409, "TXN_005_TRANSACTION_NOT_PENDING");
  }

  @Test
  void 만료되면_정리_전에는_410이고_정리_뒤에는_409이며_해지할_수_있다() throws Exception {
    Account empty = saveAccount(sender.getCustomerId(), "0.00");
    Map<String, Object> body = once(OVER_TEN_MILLION, "2027-03-03");
    body.put("fromAccountNumber", empty.getAccountNumber());
    MockHttpServletResponse pending = register(body);
    Long id = id(pending);

    clock.advance(Duration.ofMinutes(3).minusSeconds(1));
    runner.cancelExpiredOtp();
    assertThat(status(id)).isEqualTo("PENDING_OTP");
    assertError(close(empty), 409, "ACC_014_SCHEDULED_TRANSFER_EXISTS");

    clock.advance(Duration.ofSeconds(1));
    assertError(verifyOtp(id, otp(pending)), 410, "AUTH_005_OTP_EXPIRED");
    assertThat(status(id)).isEqualTo("PENDING_OTP");
    // 정리되기 전이라도 만료된 인증 대기는 해지를 막지 않는다.
    assertThat(close(empty).getStatus()).isEqualTo(200);

    runner.cancelExpiredOtp();
    assertThat(status(id)).isEqualTo("CANCELLED");
    assertError(verifyOtp(id, otp(pending)), 409, "TXN_005_TRANSACTION_NOT_PENDING");
  }

  @Test
  void 만료된_인증_대기는_스무_건에_세지_않는다() throws Exception {
    List<Long> ids = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      ids.add(registered(once(OVER_TEN_MILLION, "2027-03-03")));
    }
    assertError(register(once("1000", "2027-03-03")), 409, "SCH_001_LIMIT_EXCEEDED");
    clock.advance(Duration.ofMinutes(3));
    assertThat(register(once("1000", "2027-03-03")).getStatus()).isEqualTo(201);
    assertThat(ids).allSatisfy(id -> assertThat(status(id)).isEqualTo("PENDING_OTP"));
  }

  private MockHttpServletResponse lookup() throws Exception {
    return send(
        post("/api/v1/transfers/recipient-lookups")
            .content(json(Map.of("accountNumber", to.getAccountNumber()))));
  }

  private Long id(MockHttpServletResponse response) throws Exception {
    return data(response).get("scheduledTransferId").asLong();
  }

  private String otp(MockHttpServletResponse response) throws Exception {
    return data(response).get("demoOtpCode").asText();
  }

  private long mine() {
    return count(
        "select count(*) from scheduled_transfers where customer_id = " + sender.getCustomerId());
  }
}
