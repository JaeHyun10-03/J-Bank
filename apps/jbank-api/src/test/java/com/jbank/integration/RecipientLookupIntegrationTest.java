package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

/** 예금주 조회의 결과·횟수 제한과 최근 받는 계좌를 실제 로그인·PostgreSQL·Redis로 확인한다. */
class RecipientLookupIntegrationTest extends AbstractRoleIntegrationTest {

  private Customer sender;
  private Account senderAccount;
  private Session session;

  @BeforeEach
  void setUp() throws Exception {
    sender = saveCustomer(KycGrade.GENERAL);
    senderAccount = saveAccount(sender.getCustomerId(), "1000000.00");
    session = loginCustomer(sender);
  }

  @Test
  void 거래할_수_있는_계좌면_예금주_전체_이름을_준다() throws Exception {
    Account receiver = receiver();

    MockHttpServletResponse response = lookup(receiver.getAccountNumber());

    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(data(response).get("recipientName").asText()).isEqualTo("정민성");
    assertThat(data(response).get("accountNumber").asText()).isEqualTo(receiver.getAccountNumber());
  }

  @Test
  void 없는_계좌와_거래할_수_없는_계좌는_이름을_주지_않는다() throws Exception {
    assertRejected(lookup("999-000000-0"), 404, "TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND");
    for (AccountStatus status : List.of(AccountStatus.SUSPENDED, AccountStatus.CLOSED)) {
      Account receiver = receiver();
      changeStatus(receiver, status);
      assertRejected(
          lookup(receiver.getAccountNumber()), 409, "TXN_004_COUNTERPARTY_ACCOUNT_INVALID");
    }
  }

  @Test
  void 형식이_틀린_요청은_400이다() throws Exception {
    assertRejected(lookup(""), 400, "COMMON_001_VALIDATION_FAILED");
    assertRejected(lookup("1".repeat(21)), 400, "COMMON_001_VALIDATION_FAILED");
  }

  @Test
  void 실패한_조회까지_합쳐_30회를_넘으면_429이고_다른_고객은_막지_않는다() throws Exception {
    Account active = receiver();
    Account closed = receiver();
    changeStatus(closed, AccountStatus.CLOSED);
    for (int i = 0; i < 10; i++) {
      assertThat(lookup(active.getAccountNumber()).getStatus()).isEqualTo(200);
      assertThat(lookup(closed.getAccountNumber()).getStatus()).isEqualTo(409);
      assertThat(lookup("999-000000-0").getStatus()).isEqualTo(404);
    }

    assertRejected(lookup(active.getAccountNumber()), 429, "COMMON_008_TOO_MANY_REQUESTS");

    session = loginCustomer(saveCustomer(KycGrade.GENERAL));
    assertThat(lookup(active.getAccountNumber()).getStatus()).isEqualTo(200);
  }

  @Test
  void 이체가_없으면_최근_받는_계좌는_비어_있다() throws Exception {
    assertThat(recent()).isEmpty();
  }

  @Test
  void 최근_받는_계좌는_최근_순으로_중복_없이_5개까지다() throws Exception {
    List<Account> receivers = new ArrayList<>();
    for (int i = 0; i < 6; i++) {
      receivers.add(receiver());
      transferTo(receivers.get(i), "100.00");
    }
    transferTo(receivers.get(2), "100.00"); // 다시 보내면 맨 앞으로 온다

    assertThat(recent())
        .containsExactly(
            receivers.get(2).getAccountNumber(),
            receivers.get(5).getAccountNumber(),
            receivers.get(4).getAccountNumber(),
            receivers.get(3).getAccountNumber(),
            receivers.get(1).getAccountNumber());
  }

  @Test
  void 내_계좌와_거래할_수_없는_계좌와_끝나지_않은_이체는_빠진다() throws Exception {
    jdbcTemplate.update(
        "update accounts set current_balance_cache = 50000000 where account_id = ?",
        senderAccount.getAccountId());
    Account mine = saveAccount(sender.getCustomerId(), "0.00");
    Account closed = receiver();
    Account pending = receiver();
    Account shown = receiver();
    transferTo(shown, "100.00");
    transferTo(mine, "100.00");
    transferTo(closed, "100.00");
    changeStatus(closed, AccountStatus.CLOSED);
    transferTo(pending, "20000000.00"); // 인증 대기

    assertThat(recent()).containsExactly(shown.getAccountNumber());
  }

  private Account receiver() {
    return saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0.00");
  }

  private void changeStatus(Account account, AccountStatus status) {
    jdbcTemplate.update(
        "update accounts set status = ? where account_id = ?",
        status.name(),
        account.getAccountId());
  }

  private MockHttpServletResponse lookup(String accountNumber) throws Exception {
    return mockMvc
        .perform(
            withSession(post("/api/v1/transfers/recipient-lookups"), session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("accountNumber", accountNumber))))
        .andReturn()
        .getResponse();
  }

  private void transferTo(Account receiver, String amount) throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(
                withSession(post("/api/v1/transfers"), session)
                    .header("Idempotency-Key", UUID.randomUUID().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        json(
                            Map.of(
                                "fromAccountNumber", senderAccount.getAccountNumber(),
                                "toAccountNumber", receiver.getAccountNumber(),
                                "amount", amount))))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isIn(201, 202);
  }

  private List<String> recent() throws Exception {
    MockHttpServletResponse response =
        mockMvc
            .perform(withSession(get("/api/v1/transfers/recent-recipients"), session))
            .andReturn()
            .getResponse();
    assertThat(response.getStatus()).isEqualTo(200);
    List<String> accountNumbers = new ArrayList<>();
    for (JsonNode recipient : data(response)) {
      assertThat(recipient.get("recipientName").asText()).isEqualTo("정민성");
      accountNumbers.add(recipient.get("accountNumber").asText());
    }
    return accountNumbers;
  }

  private void assertRejected(MockHttpServletResponse response, int status, String code)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(status);
    JsonNode body = objectMapper.readTree(response.getContentAsByteArray());
    assertThat(body.at("/error/code").asText()).isEqualTo(code);
    assertThat(body.get("data").isNull()).isTrue();
    assertThat(body.toString()).doesNotContain("정민성");
  }

  private JsonNode data(MockHttpServletResponse response) throws Exception {
    return objectMapper.readTree(response.getContentAsByteArray()).get("data");
  }
}
