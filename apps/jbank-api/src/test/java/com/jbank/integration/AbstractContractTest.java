package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.MutableClock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 계약의 지급을 실제 로그인과 HTTP 요청으로 보는 시험의 공통 준비. 시계를 정한 시각에 세운다. */
@Import(AbstractContractTest.ClockTestConfig.class)
abstract class AbstractContractTest extends AbstractRoleIntegrationTest {

  /** 2026-01-02에 가입한 365일짜리 계약의 200일째. 연 3%면 100만 원의 세전 이자가 9,863원이다. */
  static final String NOW = "2026-07-21T10:00";

  static final String SUBSCRIBED_AT = "2026-01-02T15:00:00+09:00";
  static final String MATURITY_AT = "2027-01-02T15:00:00+09:00";

  @TestConfiguration
  static class ClockTestConfig {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock();
    }
  }

  @Autowired protected MutableClock clock;
  @Autowired protected JobLauncher jobLauncher;
  @Autowired private PlatformTransactionManager transactionManager;

  @Autowired
  @Qualifier("interestMaturityJob")
  private Job interestMaturityJob;

  protected Customer customer;
  protected Account account;
  protected Session session;
  protected TransactionTemplate transactions;

  @BeforeEach
  void prepareContractOwner() throws Exception {
    clock.setKst(NOW);
    transactions = new TransactionTemplate(transactionManager);
    customer = saveCustomer(KycGrade.GENERAL);
    account = saveAccount(customer.getCustomerId(), "0");
    session = loginCustomer(customer);
    // 앞 시험이 남긴 계약이 만기 배치에 섞이지 않게 멀리 미룬다.
    jdbcTemplate.update(
        "update product_contracts set maturity_at = '2100-01-01' where status = 'ACTIVE'");
  }

  /** 가입 출금 거래까지 있는 가입 중인 계약. 연 3%, 12개월이다. */
  protected Long saveContract(Account account, String amount) {
    return saveContract(account, amount, SUBSCRIBED_AT, MATURITY_AT);
  }

  protected Long saveContract(
      Account account, String amount, String subscribedAt, String maturityAt) {
    String code = "CON-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount,"
            + " contract_period_months) values (?, '정기예금', 0.03, 1, 12)",
        code);
    Long contractId =
        jdbcTemplate.queryForObject(
            "insert into product_contracts (customer_id, product_code, account_id, subscription_amount,"
                + " subscribed_at, maturity_at, status, interest_rate, contract_period_months,"
                + " early_termination_rule) values (?, ?, ?, ?::numeric, ?::timestamptz, ?::timestamptz,"
                + " 'ACTIVE', 0.03, 12, 'V1') returning contract_id",
            Long.class,
            account.getCustomerId(),
            code,
            account.getAccountId(),
            amount,
            subscribedAt,
            maturityAt);
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('SUBSCRIPTION', ?, ?::numeric, ?, 'COMPLETED')",
        account.getAccountId(),
        amount,
        "SUBSCRIBE-" + contractId);
    return contractId;
  }

  /** 가입금이 계좌에서 빠지지 않은 계약으로 만든다. */
  protected void removeSubscriptionPayment(Long contractId) {
    jdbcTemplate.update(
        "delete from transactions where idempotency_key = ?", "SUBSCRIBE-" + contractId);
  }

  protected void setStatus(Account account, String status) {
    jdbcTemplate.update(
        "update accounts set status = ? where account_id = ?", status, account.getAccountId());
  }

  protected BatchStatus runMaturityBatch(String runDate) {
    try {
      return jobLauncher
          .run(
              interestMaturityJob,
              new JobParametersBuilder()
                  .addString("runDate", runDate)
                  .addLong("unique", System.nanoTime())
                  .toJobParameters())
          .getStatus();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * @param code 상태코드와 오류 코드. 성공이면 상태코드만 있다.
   * @param data 응답의 data.
   */
  protected record Reply(String code, JsonNode data) {}

  protected Reply send(MockHttpServletRequestBuilder request, Session session) {
    try {
      var response = mockMvc.perform(withSession(request, session)).andReturn().getResponse();
      JsonNode body = objectMapper.readTree(response.getContentAsString());
      JsonNode error = body.path("error").path("code");
      return new Reply(
          response.getStatus() + (error.isTextual() ? " " + error.asText() : ""),
          body.path("data"));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  protected Reply quote(Session session, Object contractId) {
    return send(get("/api/v1/contracts/" + contractId + "/termination"), session);
  }

  protected Reply terminate(Session session, Object contractId, String total, String key) {
    return send(
        post("/api/v1/contracts/" + contractId + "/termination")
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"expectedTotalAmount\":\"" + total + "\"}"),
        session);
  }

  protected Reply receiveUnpaid(Session session, Object contractId, String account, String key) {
    return send(
        post("/api/v1/contracts/" + contractId + "/unpaid-payout")
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"accountNumber\":\"" + account + "\"}"),
        session);
  }

  protected static String key() {
    return UUID.randomUUID().toString();
  }

  /** 잔액, 계약, 거래, 고객 원장, 은행 쪽 기록, 지급 기록, 감사로그의 지금 모습. 거절된 요청의 앞뒤를 비교한다. */
  protected List<String> state() {
    return List.of(
            "select coalesce(md5(string_agg(x::text, '|' order by account_id)), '') from accounts x",
            "select coalesce(md5(string_agg(x::text, '|' order by contract_id)), '') from product_contracts x",
            "select count(*)::text from transactions",
            "select count(*)::text from ledger_entries",
            "select count(*)::text from gl_entries",
            "select count(*)::text from contract_payouts",
            "select count(*)::text from audit_log")
        .stream()
        .map(sql -> jdbcTemplate.queryForObject(sql, String.class))
        .toList();
  }

  protected String statusOf(Long contractId) {
    return jdbcTemplate.queryForObject(
        "select status from product_contracts where contract_id = ?", String.class, contractId);
  }

  protected long payoutsOf(Long contractId) {
    return jdbcTemplate.queryForObject(
        "select count(*) from contract_payouts where contract_id = ?", Long.class, contractId);
  }

  /** "거래종류 고객차대변 금액 -> 계정 차대변 금액". 계약에 지급한 거래만 나온다. */
  protected List<String> bookOf(Long contractId) {
    return jdbcTemplate.queryForList(
        """
        select concat_ws(' ', t.transaction_type, le.entry_type, le.amount, '->', gl.account_code, gl.entry_type,
            gl.amount)
        from contract_payouts p
        join transactions t on t.transaction_id in (p.principal_transaction_id, p.interest_transaction_id)
        join ledger_entries le using (transaction_id)
        join gl_entries gl using (transaction_id)
        where p.contract_id = ? order by t.transaction_id, gl.account_code
        """,
        String.class,
        contractId);
  }

  /** 감사로그에 본인의 기록 한 건이 있고, 어느 칸에도 고객의 계좌번호가 없는지 본다. */
  protected void assertAudited(String eventType, Long contractId) {
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "select actor_type || ' ' || actor_id as actor, a::text as whole from audit_log a"
                + " where event_type = ? and target_id = ?",
            eventType,
            contractId.toString());
    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst().get("actor")).isEqualTo("CUSTOMER " + customer.getCustomerId());
    List<String> accountNumbers =
        jdbcTemplate.queryForList(
            "select account_number from accounts where customer_id = ?",
            String.class,
            customer.getCustomerId());
    assertThat(rows.getFirst().get("whole").toString())
        .doesNotContain(accountNumbers.toArray(String[]::new));
  }

  /** 잔액이 기대값이고 고객 원장의 합과도 같은지 본다. */
  protected void assertBalance(Account account, String expected) {
    assertThat(
            jdbcTemplate.queryForMap(
                "select current_balance_cache::text as balance, (select coalesce(sum(case entry_type"
                    + " when 'CREDIT' then amount else -amount end), 0.00)::text from ledger_entries"
                    + " where account_id = a.account_id) as ledger from accounts a where account_id = ?",
                account.getAccountId()))
        .isEqualTo(Map.of("balance", expected, "ledger", expected));
  }
}
