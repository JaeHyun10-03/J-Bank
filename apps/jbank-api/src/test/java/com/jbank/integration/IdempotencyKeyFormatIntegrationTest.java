package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 고객이 보내는 멱등키와 시스템이 만드는 키(SUBSCRIBE-·PRINCIPAL-·INTEREST-)는 같은 칸을 쓴다. 고객이 시스템 키를 먼저 차지하면 가입 출금이 이미
 * 처리된 것으로 보여 돈이 빠지지 않는다.
 */
class IdempotencyKeyFormatIntegrationTest extends AbstractRoleIntegrationTest {

  private static final String PRODUCT_CODE = "IDEM-12M";
  private static final String SUBSCRIPTION = "1000000.00";

  private Session session;
  private Account account;

  @BeforeEach
  void setUp() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    account = saveAccount(customer.getCustomerId(), "2000000.00");
    session = loginCustomer(customer);
    jdbcTemplate.update(
        """
        insert into products
          (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months, status)
        values (?, '멱등키 시험 상품', 0.03, 10000, 12, 'ON_SALE')
        on conflict do nothing
        """,
        PRODUCT_CODE);
  }

  @Test
  void 다음_계약번호의_시스템_키로_출금해도_가입금액은_그대로_빠진다() throws Exception {
    long nextContractId = nextContractId();

    withdraw("1.00", "SUBSCRIBE-" + nextContractId)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"));
    subscribe().andExpect(status().isCreated());

    assertThat(balance()).isEqualByComparingTo("1000000.00");
    assertSubscriptionsArePaid();
  }

  @Test
  void 이_수정_전에_선점된_키가_있으면_가입_전체를_되돌린다() throws Exception {
    // 형식 검사가 없던 때 들어간 거래를 그대로 만든다. 배포 뒤에도 DB에는 남아 있다.
    long nextContractId = nextContractId();
    jdbcTemplate.update(
        """
        insert into transactions
          (transaction_type, from_account_id, amount, status, idempotency_key, processed_at)
        values ('WITHDRAWAL', ?, 1.00, 'COMPLETED', ?, now())
        """,
        account.getAccountId(),
        "SUBSCRIBE-" + nextContractId);

    subscribe()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.error.code").value("COMMON_005_CONFLICT"));

    assertThat(balance()).isEqualByComparingTo("2000000.00");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from product_contracts where contract_id = ?",
                Long.class,
                nextContractId))
        .isZero();

    // 시퀀스는 되돌아가지 않으므로 다시 가입하면 다음 번호로 정상 처리된다.
    subscribe().andExpect(status().isCreated());
    assertThat(balance()).isEqualByComparingTo("1000000.00");
  }

  static Stream<Arguments> invalidKeys() {
    return Stream.of("", " ", "PRINCIPAL-1", "INTEREST-1", "a".repeat(65), "1-1-1-1-1")
        .flatMap(
            key -> Stream.of("deposit", "withdraw", "transfer").map(p -> Arguments.of(p, key)));
  }

  @ParameterizedTest(name = "{0} [{1}]")
  @MethodSource("invalidKeys")
  void UUID가_아닌_키는_거절하고_아무것도_바꾸지_않는다(String operation, String key) throws Exception {
    long before = countTransactions();

    request(operation, "1000.00", key)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"));

    assertThat(countTransactions()).isEqualTo(before);
    assertThat(balance()).isEqualByComparingTo("2000000.00");
  }

  @Test
  void UUID는_대소문자_모두_받고_같은_키는_한_번만_처리한다() throws Exception {
    String upper = UUID.randomUUID().toString().toUpperCase(Locale.ROOT);

    withdraw("1000.00", UUID.randomUUID().toString()).andExpect(status().isCreated());
    withdraw("1000.00", upper).andExpect(status().isCreated());
    withdraw("1000.00", upper).andExpect(status().isCreated());

    assertThat(balance()).isEqualByComparingTo("1998000.00");
  }

  @Test
  void 키_형식을_검사해도_본문_검증_메시지는_그대로다() throws Exception {
    withdraw("0", UUID.randomUUID().toString())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"))
        .andExpect(jsonPath("$.error.message").isNotEmpty());
  }

  /** 계약마다 가입금액과 같은 출금 거래가 정확히 1건 있어야 한다. */
  private void assertSubscriptionsArePaid() {
    assertThat(
            jdbcTemplate.queryForObject(
                """
                select count(*) from product_contracts c
                where c.account_id = ? and (
                  select count(*) from transactions t
                  where t.idempotency_key = 'SUBSCRIBE-' || c.contract_id
                    and t.amount = c.subscription_amount
                    and t.from_account_id = c.account_id) <> 1
                """,
                Long.class,
                account.getAccountId()))
        .isZero();
  }

  private ResultActions withdraw(String amount, String key) throws Exception {
    return request("withdraw", amount, key);
  }

  private ResultActions request(String operation, String amount, String key) throws Exception {
    String path =
        operation.equals("transfer")
            ? "/api/v1/transfers"
            : "/api/v1/accounts/" + account.getAccountId() + "/" + operation;
    String body =
        operation.equals("transfer")
            ? "{\"fromAccountNumber\":\"%s\",\"toAccountNumber\":\"110-999999-9\",\"amount\":\"%s\"}"
                .formatted(account.getAccountNumber(), amount)
            : "{\"amount\":\"%s\",\"channel\":\"INTERNET_BANKING\"}".formatted(amount);
    return mockMvc.perform(
        withSession(post(path), session)
            .header("Idempotency-Key", key)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions subscribe() throws Exception {
    return mockMvc.perform(
        withSession(post("/api/v1/products/" + PRODUCT_CODE + "/subscriptions"), session)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                "{\"accountNumber\":\"%s\",\"subscriptionAmount\":\"%s\"}"
                    .formatted(account.getAccountNumber(), SUBSCRIPTION)));
  }

  /** 시퀀스가 다음에 줄 계약번호. 실제 공격자는 직전 자기 계약번호로 추측한다. */
  private long nextContractId() {
    return jdbcTemplate.queryForObject(
        """
        select case when is_called then last_value + 1 else last_value end
        from product_contracts_contract_id_seq
        """,
        Long.class);
  }

  private long countTransactions() {
    return jdbcTemplate.queryForObject("select count(*) from transactions", Long.class);
  }

  private BigDecimal balance() {
    return jdbcTemplate.queryForObject(
        "select current_balance_cache from accounts where account_id = ?",
        BigDecimal.class,
        account.getAccountId());
  }
}
