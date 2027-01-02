package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.MutableClock;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 예약이체 시험의 공통 기반. 시계를 고정하고, 시험이 끝날 때마다 돈과 회차의 불변식을 확인한다. */
@Import(AbstractScheduledTransferTest.ClockTestConfig.class)
@TestPropertySource(properties = "jbank.transfer.otp.demo-expose=true")
abstract class AbstractScheduledTransferTest extends AbstractRoleIntegrationTest {

  static final String PATH = "/api/v1/scheduled-transfers";
  static final String NOW = "2027-03-02T10:00"; // 화요일

  @TestConfiguration
  static class ClockTestConfig {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock();
    }
  }

  @Autowired protected MutableClock clock;

  protected Customer sender;
  protected Account from;
  protected Account to;
  protected Session session;

  @BeforeEach
  void prepareAccounts() throws Exception {
    clock.setKst(NOW);
    // 앞 시험이 남긴 예약이 이 시험의 실행에 섞이지 않게 멈춘다.
    jdbcTemplate.update(
        "update scheduled_transfers set status = 'CANCELLED', next_run_at = null, next_due_date = null"
            + " where status in ('ACTIVE', 'PENDING_OTP')");
    sender = saveCustomer(KycGrade.GENERAL);
    from = fundedAccount(sender, "100000.00");
    to = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0.00");
    session = loginCustomer(sender);
  }

  /** 불변식: 성공한 회차에만 완료된 거래가 하나 있고, 잔액은 원장과 같고, 해지된 계좌의 진행 중 예약은 없다. */
  @AfterEach
  void invariantsHold() {
    assertThat(
            count(
                "select count(*) from scheduled_transfer_runs r"
                    + " join scheduled_transfers s using (scheduled_transfer_id)"
                    + " left join transactions t on t.idempotency_key = r.transaction_key"
                    + " where (r.status = 'SUCCEEDED') <> (t.transaction_id is not null)"
                    + " or (r.status = 'SUCCEEDED' and (t.status <> 'COMPLETED'"
                    + " or t.transaction_id <> r.transaction_id or t.amount <> s.amount"
                    + " or t.from_account_id <> s.from_account_id or t.to_account_id <> s.to_account_id))"))
        .as("성공한 회차와 완료된 거래의 불일치")
        .isZero();
    assertThat(
            count(
                "select count(*) from accounts a where a.customer_id = "
                    + sender.getCustomerId()
                    + " and a.current_balance_cache <> (select coalesce(sum(case when entry_type = 'CREDIT'"
                    + " then amount else -amount end), 0) from ledger_entries l where l.account_id = a.account_id)"))
        .as("잔액과 원장 합의 불일치")
        .isZero();
    assertThat(
            count(
                "select count(*) from scheduled_transfers s join accounts a on a.account_id = s.from_account_id"
                    + " where a.status = 'CLOSED' and (s.status = 'ACTIVE' or (s.status = 'PENDING_OTP'"
                    + " and s.otp_expires_at > '"
                    + clock.instant()
                    + "'))"))
        .as("해지된 계좌의 진행 중 예약")
        .isZero();
  }

  /** 원장과 맞는 잔액을 가진 계좌. */
  protected Account fundedAccount(Customer owner, String balance) {
    Account account = saveAccount(owner.getCustomerId(), "0.00");
    fund(account, balance);
    return account;
  }

  protected void fund(Account account, String amount) {
    Long transactionId =
        jdbcTemplate.queryForObject(
            "insert into transactions (transaction_type, to_account_id, amount, idempotency_key, status,"
                + " processed_at) values ('DEPOSIT', ?, ?::numeric, ?, 'COMPLETED', now())"
                + " returning transaction_id",
            Long.class,
            account.getAccountId(),
            amount,
            UUID.randomUUID().toString());
    jdbcTemplate.update(
        "update accounts set current_balance_cache = current_balance_cache + ?::numeric where account_id = ?",
        amount,
        account.getAccountId());
    jdbcTemplate.update(
        "insert into ledger_entries (account_id, transaction_id, entry_type, amount,"
            + " balance_after_snapshot, occurred_at) select ?, ?, 'CREDIT', ?::numeric,"
            + " current_balance_cache, now() from accounts where account_id = ?",
        account.getAccountId(),
        transactionId,
        amount,
        account.getAccountId());
  }

  protected Map<String, Object> once(String amount, String startDate) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("fromAccountNumber", from.getAccountNumber());
    body.put("toAccountNumber", to.getAccountNumber());
    body.put("amount", amount);
    body.put("memo", "예약 메모");
    body.put("repeatType", "ONCE");
    body.put("startDate", startDate);
    return body;
  }

  protected Map<String, Object> monthly(String amount, String startDate, int dayOfMonth) {
    Map<String, Object> body = once(amount, startDate);
    body.put("repeatType", "MONTHLY");
    body.put("dayOfMonth", dayOfMonth);
    return body;
  }

  protected MockHttpServletResponse register(Map<String, Object> body) throws Exception {
    return register(body, UUID.randomUUID().toString());
  }

  protected MockHttpServletResponse register(Map<String, Object> body, String key)
      throws Exception {
    return send(post(PATH).header("Idempotency-Key", key).content(json(body)));
  }

  /** 등록하고 예약 ID를 준다. */
  protected Long registered(Map<String, Object> body) throws Exception {
    MockHttpServletResponse response = register(body);
    assertThat(response.getStatus()).as(response.getContentAsString()).isIn(201, 202);
    return data(response).get("scheduledTransferId").asLong();
  }

  protected MockHttpServletResponse verifyOtp(Long id, String otpCode) throws Exception {
    return send(
        post(PATH + "/" + id + "/otp-verifications").content(json(Map.of("otpCode", otpCode))));
  }

  protected MockHttpServletResponse cancel(Long id) throws Exception {
    return send(post(PATH + "/" + id + "/cancel"));
  }

  protected MockHttpServletResponse close(Account account) throws Exception {
    return send(delete("/api/v1/accounts/" + account.getAccountId()));
  }

  protected MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
    return mockMvc
        .perform(withSession(request, session).contentType(MediaType.APPLICATION_JSON))
        .andReturn()
        .getResponse();
  }

  protected JsonNode data(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray()).get("data");
  }

  protected String errorCode(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray()).at("/error/code").asText();
  }

  protected void assertError(MockHttpServletResponse response, int status, String code)
      throws Exception {
    assertThat(errorCode(response)).isEqualTo(code);
    assertThat(response.getStatus()).isEqualTo(status);
  }

  protected static String wrong(String otpCode) {
    return otpCode.equals("000000") ? "111111" : "000000";
  }

  protected void changeStatus(Account account, AccountStatus status) {
    jdbcTemplate.update(
        "update accounts set status = ? where account_id = ?",
        status.name(),
        account.getAccountId());
  }

  protected String status(Long id) {
    return jdbcTemplate.queryForObject(
        "select status from scheduled_transfers where scheduled_transfer_id = ?", String.class, id);
  }

  protected String nextDueDate(Long id) {
    return jdbcTemplate.queryForObject(
        "select next_due_date::text from scheduled_transfers where scheduled_transfer_id = ?",
        String.class,
        id);
  }

  /** 회차를 예정일 순서로 "예정일 상태 실패코드"로 준다. */
  protected List<String> runs(Long id) {
    return jdbcTemplate.queryForList(
        "select due_date || ' ' || status || coalesce(' ' || failure_code, '')"
            + " from scheduled_transfer_runs where scheduled_transfer_id = ? order by due_date",
        String.class,
        id);
  }

  protected BigDecimal balance(Account account) {
    return jdbcTemplate.queryForObject(
        "select current_balance_cache from accounts where account_id = ?",
        BigDecimal.class,
        account.getAccountId());
  }

  protected long count(String sql) {
    return jdbcTemplate.queryForObject(sql, Long.class);
  }
}
