package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.Race;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

/** 다시 보내거나 동시에 보낸 가입이 한 번만 처리되는지(REQ-02). 실제 로그인과 HTTP 요청으로 본다. */
class ProductSubscriptionIntegrationTest extends AbstractRoleIntegrationTest {

  private Customer customer;
  private Account account;
  private Session session;
  private String product;

  @BeforeEach
  void prepare() throws Exception {
    customer = saveCustomer(KycGrade.GENERAL);
    // 한 번 가입하면 남는 돈이 없다.
    account = saveAccount(customer.getCustomerId(), "100000");
    session = loginCustomer(customer);
    product = saveProduct();
  }

  @Test
  void 키가_없으면_400이고_가입되지_않는다() throws Exception {
    assertThat(subscribe(session, product, account, "100000", null).code())
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(contracts()).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "SUBSCRIBE-1", "1-1-1-1-1"})
  void UUID가_아닌_키는_400이고_가입되지_않는다(String key) throws Exception {
    assertThat(subscribe(session, product, account, "100000", key).code())
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(contracts()).isZero();
  }

  @Test
  void 같은_키로_다시_보내면_판매가_중지되고_잔액이_없어도_처음_결과를_받는다() throws Exception {
    String key = UUID.randomUUID().toString();
    Reply first = subscribe(session, product, account, "100000", key);
    jdbcTemplate.update(
        "update products set status = 'DISCONTINUED', min_subscription_amount = 900000 where product_code = ?",
        product);

    Reply again = subscribe(session, product, account, "100000", key);
    // 자릿수만 다른 같은 금액이다.
    Reply scaled = subscribe(session, product, account, "100000.000", key);

    assertThat(first.code()).isEqualTo("201");
    assertThat(List.of(again, scaled)).containsOnly(first);
    assertPaidOnce();
  }

  @Test
  void 한_번분의_잔액에_같은_키_20건이_동시에_와도_한_번만_가입하고_모두_처음_결과를_받는다() throws Exception {
    String key = UUID.randomUUID().toString();

    List<Reply> replies =
        Race.run(
            IntStream.range(0, 20)
                .<Callable<Reply>>mapToObj(
                    i -> () -> subscribe(session, product, account, "100000", key))
                .toList());

    assertThat(replies.stream().distinct().toList()).hasSize(1);
    assertThat(replies.get(0).code()).isEqualTo("201");
    assertPaidOnce();
  }

  @Test
  void 같은_키에_상품이나_계좌나_금액이_다르면_409다() throws Exception {
    String key = UUID.randomUUID().toString();
    jdbcTemplate.update(
        "update accounts set current_balance_cache = 1000000 where account_id = ?",
        account.getAccountId());
    Account other = saveAccount(customer.getCustomerId(), "100000");
    subscribe(session, product, account, "100000", key);

    assertThat(
            List.of(
                subscribe(session, saveProduct(), account, "100000", key).code(),
                subscribe(session, product, other, "100000", key).code(),
                subscribe(session, product, account, "100000.01", key).code()))
        .containsOnly("409 COMMON_005_CONFLICT");
    assertThat(contracts()).isEqualTo(1);
  }

  /** 서로 다른 계좌를 잠그면 계좌의 잠금으로 줄 서지 않는다. 키의 유일 제약이 둘 중 하나를 막는다. */
  @Test
  void 계좌가_다른_두_가입이_같은_키로_동시에_와도_하나만_되고_500이_아니다() throws Exception {
    for (int i = 0; i < 10; i++) {
      String key = UUID.randomUUID().toString();
      Account a = saveAccount(customer.getCustomerId(), "100000");
      Account b = saveAccount(customer.getCustomerId(), "100000");

      List<Reply> replies =
          Race.run(
              List.of(
                  () -> subscribe(session, product, a, "100000", key),
                  () -> subscribe(session, product, b, "100000", key)));

      assertThat(replies.stream().map(Reply::code))
          .containsExactlyInAnyOrder("201", "409 COMMON_005_CONFLICT");
    }
    assertThat(contracts()).isEqualTo(10);
  }

  @Test
  void 다른_고객이_쓴_키이면_403이고_계약_정보를_주지_않는다() throws Exception {
    String key = UUID.randomUUID().toString();
    subscribe(session, product, account, "100000", key);
    Customer stranger = saveCustomer(KycGrade.GENERAL);
    Account strangerAccount = saveAccount(stranger.getCustomerId(), "100000");

    Reply reply = subscribe(loginCustomer(stranger), product, strangerAccount, "100000", key);

    assertThat(reply.code()).isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(reply.data()).isEqualTo("null");
  }

  @Test
  void 거절된_가입의_키는_다시_쓸_수_있다() throws Exception {
    String key = UUID.randomUUID().toString();
    assertThat(subscribe(session, product, account, "100001", key).code())
        .isEqualTo("409 TXN_001_INSUFFICIENT_BALANCE");

    assertThat(subscribe(session, product, account, "100000", key).code()).isEqualTo("201");
    assertPaidOnce();
  }

  /** 계약 하나, 가입 출금 하나, 잔액 0원. */
  private void assertPaidOnce() {
    assertThat(contracts()).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForList(
                "select transaction_type || ' ' || amount from transactions where from_account_id = ?",
                String.class,
                account.getAccountId()))
        .containsExactly("SUBSCRIPTION 100000.00");
    assertThat(
            jdbcTemplate.queryForObject(
                "select current_balance_cache::text from accounts where account_id = ?",
                String.class,
                account.getAccountId()))
        .isEqualTo("0.00");
  }

  private long contracts() {
    return jdbcTemplate.queryForObject(
        "select count(*) from product_contracts where customer_id = ?",
        Long.class,
        customer.getCustomerId());
  }

  private String saveProduct() {
    String code = "SUB-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount,"
            + " contract_period_months) values (?, '정기예금', 0.03, 1000, 12)",
        code);
    return code;
  }

  /**
   * @param code 상태코드와 오류 코드. 성공이면 상태코드만 있다.
   * @param data 응답의 data. 시각은 적은 방법이 달라도 같은 순간이면 같게 만든다.
   */
  private record Reply(String code, String data) {}

  private Reply subscribe(
      Session session, String productCode, Account account, String amount, String key)
      throws Exception {
    var request =
        withSession(post("/api/v1/products/" + productCode + "/subscriptions"), session)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                json(
                    Map.of(
                        "accountNumber",
                        account.getAccountNumber(),
                        "subscriptionAmount",
                        amount)));
    if (key != null) {
      request.header("Idempotency-Key", key);
    }
    var response = mockMvc.perform(request).andReturn().getResponse();
    JsonNode body = objectMapper.readTree(response.getContentAsString());
    List<String> code = new ArrayList<>(List.of(String.valueOf(response.getStatus())));
    if (body.path("error").hasNonNull("code")) {
      code.add(body.path("error").path("code").asText());
    }
    return new Reply(code.stream().collect(Collectors.joining(" ")), body.path("data").toString());
  }
}
