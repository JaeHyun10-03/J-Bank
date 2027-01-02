package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.LockWaits;
import com.jbank.testsupport.Race;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.core.BatchStatus;

/** 받지 못한 만기 금액의 지급(REQ-07·08). 만기일이 2026-07-21인 계약을 그날 받는다. */
class UnpaidPayoutIntegrationTest extends AbstractContractTest {

  private static final String TODAY = "2026-07-21";
  private static final String NO_UNPAID = "409 PRD_007_NO_UNPAID_AMOUNT";

  private Account receiver;

  @BeforeEach
  void prepareReceiver() {
    receiver = saveAccount(customer.getCustomerId(), "0");
  }

  /** (가) 예전 만기 배치가 이자만 주고 끝낸 계약. */
  private Long saveInterestOnlyContract(Account account) {
    Long contractId = saveMaturedContract(account);
    jdbcTemplate.update(
        "update product_contracts set status = 'MATURED', interest_rate = null,"
            + " contract_period_months = null, early_termination_rule = null where contract_id = ?",
        contractId);
    return contractId;
  }

  /** (나) 만기일이 됐지만 가입 계좌가 해지된 계약. */
  private Long saveClosedAccountContract() {
    Account closed = saveAccount(customer.getCustomerId(), "0");
    setStatus(closed, "CLOSED");
    return saveMaturedContract(closed);
  }

  private Long saveMaturedContract(Account account) {
    return saveContract(
        account, "1000000", "2025-07-21T15:00:00+09:00", "2026-07-21T15:00:00+09:00");
  }

  private Reply receive(Long contractId, String key) {
    return receiveUnpaid(session, contractId, receiver.getAccountNumber(), key);
  }

  @Test
  void 이자를_예전에_받은_계약은_원금만_미지급금에서_준다() {
    Long contractId = saveInterestOnlyContract(account);

    Reply reply = receive(contractId, key());

    assertThat(reply.code()).isEqualTo("200");
    assertThat(reply.data().path("payoutType").asText()).isEqualTo("UNPAID");
    assertThat(reply.data().path("totalAmount").asText()).isEqualTo("1000000.00");
    assertThat(reply.data().path("accountNumber").asText()).isEqualTo(receiver.getAccountNumber());
    for (String name :
        List.of("appliedRate", "heldDays", "grossInterest", "incomeTax", "localIncomeTax")) {
      assertThat(reply.data().get(name).isNull()).as(name).isTrue();
    }
    assertThat(bookOf(contractId))
        .containsExactly("UNPAID_PRINCIPAL CREDIT 1000000.00 -> UNPAID_PRINCIPAL DEBIT 1000000.00");
    assertThat(statusOf(contractId)).isEqualTo("MATURED");
    assertBalance(receiver, "1000000.00");
    assertBalance(account, "0.00");
    assertThat(
            jdbcTemplate.queryForList(
                "select actor_type || ' ' || actor_id from audit_log where event_type = 'UNPAID_AMOUNT_PAID'"
                    + " and target_id = ?",
                String.class,
                contractId.toString()))
        .containsExactly("CUSTOMER " + customer.getCustomerId());
  }

  @Test
  void 가입_계좌가_해지된_만기_계약은_원금과_세후_이자를_준다() {
    Long contractId = saveClosedAccountContract();

    Reply reply = receive(contractId, key());

    assertThat(reply.code()).isEqualTo("200");
    assertThat(reply.data().path("totalAmount").asText()).isEqualTo("1025380.00");
    assertThat(reply.data().path("heldDays").asInt()).isEqualTo(365);
    assertThat(bookOf(contractId))
        .containsExactly(
            "MATURITY_PRINCIPAL CREDIT 1000000.00 -> TIME_DEPOSIT DEBIT 1000000.00",
            "INTEREST CREDIT 25380.00 -> INTEREST_EXPENSE DEBIT 30000.00",
            "INTEREST CREDIT 25380.00 -> WITHHOLDING_TAX CREDIT 4620.00");
    assertThat(statusOf(contractId)).isEqualTo("MATURED");
    assertThat(runMaturityBatch(TODAY)).isEqualTo(BatchStatus.COMPLETED);
    assertBalance(receiver, "1025380.00");
  }

  @Test
  void 가입_계좌가_살아_있어도_받지_못한_원금은_그_계좌로_받을_수_있다() {
    Long contractId = saveInterestOnlyContract(receiver);

    assertThat(receive(contractId, key()).code()).isEqualTo("200");
    assertBalance(receiver, "1000000.00");
  }

  // 키의 형식을 제한하기 전에는 고객이 만기 지급의 키를 먼저 쓸 수 있었다.
  @Test
  void 고객이_만기_지급의_키를_먼저_쓴_계약도_받을_수_있다() {
    Long contractId = saveInterestOnlyContract(account);
    jdbcTemplate.update(
        "insert into transactions (transaction_type, to_account_id, amount, idempotency_key, status)"
            + " values ('DEPOSIT', ?, 1, ?, 'COMPLETED')",
        account.getAccountId(),
        "PRINCIPAL-" + contractId);

    assertThat(receive(contractId, key()).code()).isEqualTo("200");
  }

  @Test
  void 받을_돈이_없는_계약은_409이고_아무것도_바뀌지_않는다() {
    Long active = saveContract(account, "1000000");
    Long maturedToday = saveMaturedContract(account);
    Account closed = saveAccount(customer.getCustomerId(), "0");
    setStatus(closed, "CLOSED");
    Long notYet =
        saveContract(closed, "1000000", "2025-07-22T00:00:00+09:00", "2026-07-22T00:00:00+09:00");
    Long paidByBatch = saveMaturedContract(saveAccount(customer.getCustomerId(), "0"));
    jdbcTemplate.update(
        "update product_contracts set status = 'MATURED' where contract_id = ?", paidByBatch);
    // 지급 기록이 생기기 전의 만기 지급
    jdbcTemplate.update(
        "insert into transactions (transaction_type, to_account_id, amount, idempotency_key, status)"
            + " values ('MATURITY_PRINCIPAL', ?, 1000000, ?, 'COMPLETED')",
        account.getAccountId(),
        "PRINCIPAL-" + paidByBatch);
    Long received = saveInterestOnlyContract(account);
    receive(received, key());
    Long terminated = saveContract(account, "1000000");
    terminate(session, terminated, "1008353", key());
    List<String> before = state();

    assertThat(List.of(active, maturedToday, notYet, paidByBatch, received, terminated))
        .allSatisfy(id -> assertThat(receive(id, key()).code()).isEqualTo(NO_UNPAID));
    assertThat(state()).isEqualTo(before);
  }

  @Test
  void 가입금이_빠지지_않은_계약은_문의하라고_안내한다() {
    Long interestOnly = saveInterestOnlyContract(account);
    Long closedAccount = saveClosedAccountContract();
    removeSubscriptionPayment(interestOnly);
    removeSubscriptionPayment(closedAccount);
    List<String> before = state();

    assertThat(List.of(interestOnly, closedAccount))
        .allSatisfy(
            id -> assertThat(receive(id, key()).code()).isEqualTo("409 PRD_005_PAYOUT_ON_HOLD"));
    assertThat(state()).isEqualTo(before);
  }

  @Test
  void 본인의_정상_계좌로만_받을_수_있다() throws Exception {
    Long contractId = saveInterestOnlyContract(account);
    Customer stranger = saveCustomer(KycGrade.GENERAL);
    Account strangers = saveAccount(stranger.getCustomerId(), "0");
    Session strangerSession = loginCustomer(stranger);
    List<String> before = state();

    assertThat(
            List.of(
                receiveUnpaid(session, contractId, strangers.getAccountNumber(), key()).code(),
                receiveUnpaid(session, contractId, "110-none", key()).code(),
                receiveUnpaid(strangerSession, contractId, strangers.getAccountNumber(), key())
                    .code(),
                receive(999999999L, key()).code()))
        .containsOnly("404 COMMON_004_NOT_FOUND");
    assertThat(state()).isEqualTo(before);
    for (String status : List.of("SUSPENDED", "DORMANT", "CLOSED")) {
      setStatus(receiver, status);
      assertThat(receive(contractId, key()).code()).isEqualTo("409 ACC_009_ACCOUNT_STATUS_INVALID");
    }
    assertThat(receiveUnpaid(session, contractId, " ", key()).code())
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(payoutsOf(contractId)).isZero();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void 같은_키_20건이_동시에_와도_한_번만_지급하고_다시_보내도_처음_결과를_받는다(boolean interestOnly) throws Exception {
    Long contractId =
        interestOnly ? saveInterestOnlyContract(account) : saveClosedAccountContract();
    String key = key();

    List<Reply> replies =
        Race.run(
            IntStream.range(0, 20)
                .<Callable<Reply>>mapToObj(i -> () -> receive(contractId, key))
                .toList());
    replies.add(receive(contractId, key));

    assertThat(replies.stream().distinct().toList()).hasSize(1);
    assertThat(replies.getFirst().code()).isEqualTo("200");
    assertBalance(receiver, interestOnly ? "1000000.00" : "1025380.00");
  }

  @Test
  void 같은_키에_계약이나_계좌가_다르면_409이고_다른_고객이면_403이다() throws Exception {
    Long contractId = saveInterestOnlyContract(account);
    Long other = saveInterestOnlyContract(account);
    String key = key();
    receive(contractId, key);
    Customer stranger = saveCustomer(KycGrade.GENERAL);

    assertThat(receive(other, key).code()).isEqualTo("409 COMMON_005_CONFLICT");
    assertThat(receiveUnpaid(session, contractId, account.getAccountNumber(), key).code())
        .isEqualTo("409 COMMON_005_CONFLICT");
    assertThat(
            receiveUnpaid(loginCustomer(stranger), contractId, receiver.getAccountNumber(), key)
                .code())
        .isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(payoutsOf(other)).isZero();
  }

  @Test
  void 해지에_쓴_키로_미지급금을_받거나_그_반대면_409다() {
    Long active = saveContract(account, "1000000");
    Long unpaid = saveInterestOnlyContract(account);
    String terminationKey = key();
    terminate(session, active, "1008353", terminationKey);
    assertThat(receive(unpaid, terminationKey).code()).isEqualTo("409 COMMON_005_CONFLICT");

    String unpaidKey = key();
    receive(unpaid, unpaidKey);
    Long another = saveContract(account, "1000000");
    assertThat(terminate(session, another, "1008353", unpaidKey).code())
        .isEqualTo("409 COMMON_005_CONFLICT");
    assertThat(statusOf(another)).isEqualTo("ACTIVE");
  }

  /** 받을 계좌가 서로 달라 계좌의 잠금으로는 줄 서지 않는다. */
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void 서로_다른_계좌로_동시에_받아도_한_번만_지급한다(boolean interestOnly) throws Exception {
    Account second = saveAccount(customer.getCustomerId(), "0");
    for (int i = 0; i < 5; i++) {
      Long contractId =
          interestOnly ? saveInterestOnlyContract(account) : saveClosedAccountContract();
      List<Reply> replies =
          Race.run(
              List.of(
                  () -> receive(contractId, key()),
                  () -> receiveUnpaid(session, contractId, second.getAccountNumber(), key())));
      assertThat(replies).extracting(Reply::code).containsExactlyInAnyOrder("200", NO_UNPAID);

      // 키까지 같으면 내용이 다른 요청이다.
      Long next = interestOnly ? saveInterestOnlyContract(account) : saveClosedAccountContract();
      String key = key();
      List<Reply> sameKey =
          Race.run(
              List.of(
                  () -> receive(next, key),
                  () -> receiveUnpaid(session, next, second.getAccountNumber(), key)));
      assertThat(sameKey)
          .extracting(Reply::code)
          .containsExactlyInAnyOrder("200", "409 COMMON_005_CONFLICT");
    }
  }

  /** 배치의 한 묶음에 해지된 계좌의 계약과, 그 돈을 받을 정상 계좌의 계약이 차례로 있다. */
  @Test
  void 받는_동안_배치가_돌아도_교착_없이_모두_한_번씩_지급한다() throws Exception {
    Long unpaid = saveClosedAccountContract();
    Long normal = saveMaturedContract(receiver);
    Long second = saveMaturedContract(receiver);

    var outcome =
        LockWaits.run(
            transactions,
            jdbcTemplate,
            () -> receive(unpaid, key()),
            () -> runMaturityBatch(TODAY));

    assertThat(outcome.first().code()).isEqualTo("200");
    assertThat(outcome.second()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(List.of(unpaid, normal, second))
        .allSatisfy(id -> assertThat(payoutsOf(id)).isEqualTo(1));
    assertBalance(receiver, "3076140.00");
  }

  @Test
  void 배치와_받기를_거듭_겹쳐도_교착이_없고_지급은_한_번씩이다() throws Exception {
    for (int i = 0; i < 10; i++) {
      Account target = saveAccount(customer.getCustomerId(), "0");
      Long before = saveMaturedContract(target);
      Long unpaid = saveClosedAccountContract();
      Long after = saveMaturedContract(target);

      List<Object> results =
          Race.run(
              List.of(
                  () -> runMaturityBatch(TODAY),
                  () -> receiveUnpaid(session, unpaid, target.getAccountNumber(), key()).code()));

      assertThat(results).containsExactly(BatchStatus.COMPLETED, "200");
      assertThat(List.of(before, unpaid, after))
          .allSatisfy(id -> assertThat(payoutsOf(id)).isEqualTo(1));
      assertBalance(target, "3076140.00");
    }
  }

  /** 배치가 지급할 계약은 받을 수 없다. 거절이 아무것도 잠그지 않아 배치와 서로 기다리지 않는다. */
  @Test
  void 배치가_지급할_계약을_다른_계좌로_받겠다는_요청은_409이고_배치는_모두_지급한다() throws Exception {
    for (int i = 0; i < 10; i++) {
      Account a = saveAccount(customer.getCustomerId(), "0");
      Account b = saveAccount(customer.getCustomerId(), "0");
      Long first = saveMaturedContract(a);
      Long second = saveMaturedContract(b);

      List<Object> results =
          Race.run(
              List.of(
                  () -> runMaturityBatch(TODAY),
                  () -> receiveUnpaid(session, first, b.getAccountNumber(), key()).code()));

      assertThat(results).containsExactly(BatchStatus.COMPLETED, NO_UNPAID);
      assertThat(List.of(first, second)).extracting(this::statusOf).containsOnly("MATURED");
      assertBalance(a, "1025380.00");
      assertBalance(b, "1025380.00");
    }
  }
}
