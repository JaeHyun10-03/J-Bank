package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.LockWaits;
import com.jbank.testsupport.Race;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.http.MediaType;

/** 중도해지의 예상과 실행(REQ-04~07). */
class ContractTerminationIntegrationTest extends AbstractContractTest {

  private static final String TOTAL = "1008353.00";

  @AfterEach
  void repairTables() {
    jdbcTemplate.execute("alter table contract_payouts drop constraint if exists force_failure");
  }

  @Test
  void 예상_조회는_해지할_때와_만기에_받을_금액을_주고_아무것도_바꾸지_않는다() {
    Long contractId = saveContract(account, "1000000");
    List<String> before = state();

    Reply reply = quote(session, contractId);

    assertThat(reply.code()).isEqualTo("200");
    assertThat(reply.data().toString())
        .isEqualTo(
            ("{'contractNumber':'%d','heldDays':200,'appliedRate':'0.018000','principal':'1000000.00',"
                    + "'grossInterest':'9863.00','incomeTax':'1380.00','localIncomeTax':'130.00',"
                    + "'totalAmount':'1008353.00','accountNumber':'%s','maturityTotalAmount':'1025380.00'}")
                .replace('\'', '"')
                .formatted(contractId, account.getAccountNumber()));
    assertThat(state()).isEqualTo(before);
  }

  @Test
  void 해지하면_원금과_세후_이자가_들어오고_장부와_지급_기록이_남는다() {
    Long contractId = saveContract(account, "1000000");

    Reply reply = terminate(session, contractId, TOTAL, key());

    assertThat(reply.code()).isEqualTo("200");
    assertThat(reply.data().path("payoutType").asText()).isEqualTo("EARLY_TERMINATION");
    assertThat(reply.data().path("totalAmount").asText()).isEqualTo(TOTAL);
    assertThat(reply.data().path("accountNumber").asText()).isEqualTo(account.getAccountNumber());
    assertThat(statusOf(contractId)).isEqualTo("TERMINATED");
    assertBalance(account, TOTAL);
    assertThat(bookOf(contractId))
        .containsExactly(
            "TERMINATED_PRINCIPAL CREDIT 1000000.00 -> TIME_DEPOSIT DEBIT 1000000.00",
            "INTEREST CREDIT 8353.00 -> INTEREST_EXPENSE DEBIT 9863.00",
            "INTEREST CREDIT 8353.00 -> WITHHOLDING_TAX CREDIT 1510.00");
    assertThat(
            jdbcTemplate.queryForList(
                "select actor_type || ' ' || actor_id from audit_log where event_type = 'CONTRACT_TERMINATED'"
                    + " and target_id = ?",
                String.class,
                contractId.toString()))
        .containsExactly("CUSTOMER " + customer.getCustomerId());
    // 만기가 지난 뒤의 배치도 다시 지급하지 않는다.
    assertThat(runMaturityBatch("2027-01-02")).isEqualTo(BatchStatus.COMPLETED);
    assertBalance(account, TOTAL);
  }

  @Test
  void 가입한_날_해지하면_이자가_없어도_원금을_돌려준다() {
    clock.setKst("2026-01-02T23:59:59");
    Long contractId = saveContract(account, "1000000");

    assertThat(terminate(session, contractId, "1000000", key()).code()).isEqualTo("200");

    assertBalance(account, "1000000.00");
    assertThat(bookOf(contractId))
        .containsExactly("TERMINATED_PRINCIPAL CREDIT 1000000.00 -> TIME_DEPOSIT DEBIT 1000000.00");
  }

  @Test
  void 가입한_뒤_상품을_바꿔도_해지_금액은_그대로다() {
    Long contractId = saveContract(account, "1000000");
    jdbcTemplate.update(
        "update products set interest_rate = 0.01, contract_period_months = 6, status = 'DISCONTINUED'");

    assertThat(quote(session, contractId).data().path("totalAmount").asText()).isEqualTo(TOTAL);
  }

  @Test
  void 이전_버전이_조건_없이_넣은_계약은_지금의_상품_조건으로_해지한다() {
    Long contractId = saveContract(account, "1000000");
    jdbcTemplate.update(
        "update product_contracts set interest_rate = null, contract_period_months = null,"
            + " early_termination_rule = null where contract_id = ?",
        contractId);

    assertThat(terminate(session, contractId, TOTAL, key()).code()).isEqualTo("200");
  }

  @Test
  void 같은_키로_다시_보내면_처음_결과를_받고_다른_키이면_끝난_계약이라고_답한다() {
    Long contractId = saveContract(account, "1000000");
    String key = key();
    Reply first = terminate(session, contractId, TOTAL, key);
    // 날짜가 바뀌고 계좌가 정지돼도 이미 끝난 해지의 답은 같다.
    clock.setKst("2027-03-01T00:00");
    setStatus(account, "SUSPENDED");

    assertThat(terminate(session, contractId, "1008353", key)).isEqualTo(first);
    assertThat(terminate(session, contractId, TOTAL, key()).code())
        .isEqualTo("409 PRD_003_CONTRACT_ENDED");
    assertThat(payoutsOf(contractId)).isEqualTo(1);
  }

  @Test
  void 같은_키_20건이_동시에_와도_한_번만_지급하고_모두_처음_결과를_받는다() throws Exception {
    Long contractId = saveContract(account, "1000000");
    String key = key();

    List<Reply> replies =
        Race.run(
            IntStream.range(0, 20)
                .<Callable<Reply>>mapToObj(i -> () -> terminate(session, contractId, TOTAL, key))
                .toList());

    assertThat(replies.stream().distinct().toList()).hasSize(1);
    assertThat(replies.getFirst().code()).isEqualTo("200");
    assertBalance(account, TOTAL);
  }

  @Test
  void 같은_키에_계약이나_총액이_다르면_409이고_다른_고객이면_403이다() throws Exception {
    Long contractId = saveContract(account, "1000000");
    Long other = saveContract(account, "1000000");
    String key = key();
    terminate(session, contractId, TOTAL, key);
    Customer stranger = saveCustomer(KycGrade.GENERAL);
    Long strangers = saveContract(saveAccount(stranger.getCustomerId(), "0"), "1000000");

    assertThat(terminate(session, other, TOTAL, key).code()).isEqualTo("409 COMMON_005_CONFLICT");
    assertThat(terminate(session, contractId, "1008354", key).code())
        .isEqualTo("409 COMMON_005_CONFLICT");
    Reply reply = terminate(loginCustomer(stranger), strangers, TOTAL, key);
    assertThat(reply.code()).isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(reply.data().isNull()).isTrue();
    assertThat(statusOf(other)).isEqualTo("ACTIVE");
    assertThat(statusOf(strangers)).isEqualTo("ACTIVE");
  }

  /** 서로 다른 계좌를 잠그면 계좌의 잠금으로 줄 서지 않는다. 키의 유일 제약이 둘 중 하나를 막는다. */
  @Test
  void 계좌가_다른_두_계약을_같은_키로_동시에_해지하면_하나만_되고_500이_아니다() throws Exception {
    for (int i = 0; i < 10; i++) {
      Long a = saveContract(saveAccount(customer.getCustomerId(), "0"), "1000000");
      Long b = saveContract(saveAccount(customer.getCustomerId(), "0"), "1000000");
      String key = key();

      List<Reply> replies =
          Race.run(
              List.of(
                  () -> terminate(session, a, TOTAL, key),
                  () -> terminate(session, b, TOTAL, key)));

      assertThat(replies.stream().map(Reply::code))
          .containsExactlyInAnyOrder("200", "409 COMMON_005_CONFLICT");
      assertThat(List.of(statusOf(a), statusOf(b)))
          .containsExactlyInAnyOrder("TERMINATED", "ACTIVE");
    }
  }

  @Test
  void 자정을_넘겨_금액이_달라지면_409이고_그_키로_새_금액을_다시_보낼_수_있다() {
    Long contractId = saveContract(account, "1000000");
    clock.setKst("2026-07-20T23:59:59");
    String yesterday = quote(session, contractId).data().path("totalAmount").asText();
    clock.setKst("2026-07-21T00:00");
    List<String> before = state();
    String key = key();

    assertThat(terminate(session, contractId, yesterday, key).code())
        .isEqualTo("409 PRD_006_PAYOUT_AMOUNT_CHANGED");
    assertThat(state()).isEqualTo(before);

    assertThat(yesterday).isNotEqualTo(TOTAL);
    assertThat(terminate(session, contractId, TOTAL, key).code()).isEqualTo("200");
  }

  /** 어느 경우에도 예상 조회와 실행의 이유가 같고 아무것도 바뀌지 않는다. */
  @ParameterizedTest
  @CsvSource({
    "update product_contracts set status = 'MATURED' where contract_id = :id, 409 PRD_003_CONTRACT_ENDED",
    "update product_contracts set status = 'TERMINATED' where contract_id = :id, 409 PRD_003_CONTRACT_ENDED",
    "delete from transactions where idempotency_key = 'SUBSCRIBE-:id', 409 PRD_005_PAYOUT_ON_HOLD",
    // 만기 시각은 오후지만 만기일의 첫 순간부터 만기다.
    "update product_contracts set maturity_at = '2026-07-21T15:00:00+09:00' where contract_id = :id, 409 PRD_004_CONTRACT_MATURED",
    "update accounts set status = 'SUSPENDED' where account_id = :account, 409 ACC_009_ACCOUNT_STATUS_INVALID",
    "update accounts set status = 'DORMANT' where account_id = :account, 409 ACC_009_ACCOUNT_STATUS_INVALID",
    "update accounts set status = 'CLOSED' where account_id = :account, 409 ACC_009_ACCOUNT_STATUS_INVALID",
  })
  void 해지할_수_없는_계약은_이유를_알리고_거절한다(String change, String expected) {
    clock.setKst("2026-07-21T00:00");
    Long contractId = saveContract(account, "1000000");
    assertThat(
            jdbcTemplate.update(
                change
                    .replace(":id", contractId.toString())
                    .replace(":account", account.getAccountId().toString())))
        .isEqualTo(1);
    List<String> before = state();

    assertThat(quote(session, contractId)).extracting(Reply::code).isEqualTo(expected);
    assertThat(terminate(session, contractId, TOTAL, key()))
        .extracting(Reply::code)
        .isEqualTo(expected);

    assertThat(quote(session, contractId).data().isNull()).isTrue();
    assertThat(state()).isEqualTo(before);
  }

  @Test
  void 만기일_전날까지는_해지할_수_있다() {
    Long contractId = saveContract(account, "1000000");
    clock.setKst("2027-01-01T23:59:59");
    assertThat(quote(session, contractId).code()).isEqualTo("200");

    clock.setKst("2027-01-02T00:00");
    assertThat(quote(session, contractId).code()).isEqualTo("409 PRD_004_CONTRACT_MATURED");
  }

  @Test
  void 없는_계약과_남의_계약은_똑같이_404다() throws Exception {
    Long contractId = saveContract(account, "1000000");
    Session stranger = loginCustomer(saveCustomer(KycGrade.GENERAL));
    List<String> before = state();

    assertThat(
            List.of(
                quote(stranger, contractId),
                quote(stranger, 999999999),
                terminate(stranger, contractId, TOTAL, key()),
                terminate(stranger, 999999999, TOTAL, key())))
        .extracting(Reply::code)
        .containsOnly("404 COMMON_004_NOT_FOUND");
    assertThat(state()).isEqualTo(before);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"{}", "{\"expectedTotalAmount\":null}", "{\"expectedTotalAmount\":\"x\"}", ""})
  void 총액이_없거나_숫자가_아니면_400이다(String body) {
    Long contractId = saveContract(account, "1000000");

    assertThat(
            send(
                    post("/api/v1/contracts/" + contractId + "/termination")
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body),
                    session)
                .code())
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(terminate(session, contractId, TOTAL, "TERMINATED-1").code())
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(statusOf(contractId)).isEqualTo("ACTIVE");
  }

  @Test
  void 마지막_저장이_실패하면_모두_되돌아가고_다시_해지할_수_있다() {
    Long contractId = saveContract(account, "1000000");
    List<String> before = state();
    jdbcTemplate.execute(
        "alter table contract_payouts add constraint force_failure check (payout_id < 0) not valid");

    String key = key();
    assertThat(terminate(session, contractId, TOTAL, key).code()).startsWith("500");
    assertThat(state()).isEqualTo(before);

    repairTables();
    assertThat(terminate(session, contractId, TOTAL, key).code()).isEqualTo("200");
    assertBalance(account, TOTAL);
  }

  @Test
  void 다른_키의_해지가_겹치면_먼저_잠근_쪽만_지급한다() throws Exception {
    Long contractId = saveContract(account, "1000000");

    var outcome =
        LockWaits.run(
            transactions,
            jdbcTemplate,
            () -> terminate(session, contractId, TOTAL, key()),
            () -> terminate(session, contractId, TOTAL, key()));

    assertThat(outcome.first().code()).isEqualTo("200");
    assertThat(outcome.second().code()).isEqualTo("409 PRD_003_CONTRACT_ENDED");
    assertBalance(account, TOTAL);
  }

  /** 시계를 만기일로 옮긴 배치와 그 직전에 잠금을 얻은 해지. 배치는 그 계약만 건너뛴다. */
  @Test
  void 배치가_계약을_읽은_뒤_해지되면_그_계약만_건너뛰고_나머지를_지급한다() throws Exception {
    Account other = saveAccount(customer.getCustomerId(), "0");
    Long contractId = saveContract(account, "1000000");
    Long sameAccount = saveContract(account, "500000");
    Long otherAccount = saveContract(other, "1000000");

    var outcome =
        LockWaits.run(
            transactions,
            jdbcTemplate,
            () -> terminate(session, contractId, TOTAL, key()),
            () -> runMaturityBatch("2027-01-02"));

    assertThat(outcome.first().code()).isEqualTo("200");
    assertThat(outcome.second()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(List.of(contractId, sameAccount, otherAccount))
        .extracting(this::statusOf)
        .containsExactly("TERMINATED", "MATURED", "MATURED");
    // 1,008,353 + 500,000 + 15,000 − 2,100 − 210
    assertBalance(account, "1521043.00");
    assertBalance(other, "1025380.00");
  }

  @Test
  void 해지와_계좌_해지가_겹치면_돈이_들어온_계좌는_닫히지_않는다() throws Exception {
    Long contractId = saveContract(account, "1000000");

    var outcome =
        LockWaits.run(
            transactions,
            jdbcTemplate,
            () -> terminate(session, contractId, TOTAL, key()),
            () -> send(delete("/api/v1/accounts/" + account.getAccountId()), session));

    assertThat(outcome.first().code()).isEqualTo("200");
    assertThat(outcome.second().code()).isEqualTo("409 ACC_008_BALANCE_NOT_ZERO");
  }

  @Test
  void 해지와_같은_계좌의_이체가_섞여도_모두_끝나고_잔액이_맞는다() throws Exception {
    jdbcTemplate.update(
        "update accounts set current_balance_cache = 100000 where account_id = ?",
        account.getAccountId());
    Account receiver = saveAccount(customer.getCustomerId(), "0");
    List<Long> contracts =
        IntStream.range(0, 5).mapToObj(i -> saveContract(account, "1000000")).toList();
    List<Callable<Reply>> requests = new ArrayList<>();
    contracts.forEach(id -> requests.add(() -> terminate(session, id, TOTAL, key())));
    for (int i = 0; i < 5; i++) {
      requests.add(
          () ->
              send(
                  post("/api/v1/transfers")
                      .header("Idempotency-Key", key())
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(
                          json(
                              Map.of(
                                  "fromAccountNumber", account.getAccountNumber(),
                                  "toAccountNumber", receiver.getAccountNumber(),
                                  "amount", "1000"))),
                  session));
    }

    assertThat(Race.run(requests)).extracting(Reply::code).allMatch(code -> code.startsWith("20"));

    // 100,000 + 5 × 1,008,353 − 5 × 1,000
    assertThat(
            jdbcTemplate.queryForObject(
                "select current_balance_cache::text from accounts where account_id = ?",
                String.class,
                account.getAccountId()))
        .isEqualTo("5136765.00");
  }

  @Test
  void 해지한_거래가_거래내역에_나온다() {
    Long contractId = saveContract(account, "1000000");
    terminate(session, contractId, TOTAL, key());

    assertThat(
            send(get("/api/v1/accounts/" + account.getAccountId() + "/transactions"), session)
                .data()
                .path("content"))
        .extracting(row -> row.path("type").asText() + " " + row.path("amount").asText())
        .contains("TERMINATED_PRINCIPAL 1000000.00", "INTEREST 8353.00");
  }
}
