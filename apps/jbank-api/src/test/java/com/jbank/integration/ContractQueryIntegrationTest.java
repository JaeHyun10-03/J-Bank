package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.KycGrade;
import jakarta.persistence.EntityManagerFactory;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 상품의 금리표와 계약 목록의 받을 금액·지급 내역·받지 못한 돈(REQ-14·15). */
class ContractQueryIntegrationTest extends AbstractContractTest {

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void 상품은_세금의_비율과_만기_전_해지_금리표를_준다() {
    String code = productOf(saveContract(account, "1000000"));
    String lowRate = productOf(saveContract(account, "1000000"));
    jdbcTemplate.update(
        "update products set interest_rate = 0.0005 where product_code = ?", lowRate);

    assertThat(ratesOf(code))
        .isEqualTo(
            "0.154 {'firstMonthRate':'0.001000','tiers':[{'fromPercent':0,'rate':'0.012000'},"
                + "{'fromPercent':50,'rate':'0.018000'},{'fromPercent':75,'rate':'0.024000'}]}");
    // 첫 달의 금리는 가입 금리를 넘지 않는다.
    assertThat(ratesOf(lowRate)).contains("'firstMonthRate':'0.000500'");
  }

  @Test
  void 가입_중인_계약은_가입할_때의_금리와_만기에_받을_세후_금액을_준다() {
    Long contractId = saveContract(account, "1000000");
    jdbcTemplate.update(
        "update products set interest_rate = 0.01, status = 'DISCONTINUED' where product_code = ?",
        productOf(contractId));

    JsonNode contract = contractOf(contractId);

    assertThat(contract.path("productName").asText()).isEqualTo("정기예금");
    assertThat(new java.math.BigDecimal(contract.path("interestRate").asText()))
        .isEqualByComparingTo("0.03");
    assertThat(contract.path("receivableAmount").asText()).isEqualTo("1025380.00");
    assertThat(contract.path("accountNumber").asText()).isEqualTo(account.getAccountNumber());
    assertThat(contract.path("accountStatus").asText()).isEqualTo("ACTIVE");
    assertThat(contract.path("payoutIssue").isNull()).isTrue();
    assertThat(contract.path("payout").isNull()).isTrue();
  }

  @Test
  void 해지한_계약은_해지할_때의_응답과_같은_지급_내역을_준다() {
    Long contractId = saveContract(account, "1000000");
    Reply terminated = terminate(session, contractId, "1008353", key());

    JsonNode contract = contractOf(contractId);

    assertThat(contract.path("status").asText()).isEqualTo("TERMINATED");
    assertThat(contract.path("payout")).isEqualTo(terminated.data());
    assertThat(contract.path("receivableAmount").isNull()).isTrue();
  }

  @Test
  void 지급_기록이_없는_예전_만기_계약은_금리와_금액을_지어내지_않는다() {
    Long contractId = saveInterestOnly(account);
    jdbcTemplate.update(
        "insert into transactions (transaction_type, to_account_id, amount, idempotency_key, status)"
            + " values ('MATURITY_PRINCIPAL', ?, 1000000, ?, 'COMPLETED')",
        account.getAccountId(),
        "PRINCIPAL-" + contractId);

    JsonNode contract = contractOf(contractId);

    for (String name : List.of("interestRate", "receivableAmount", "payoutIssue", "payout")) {
      assertThat(contract.get(name).isNull()).as(name).isTrue();
    }
    assertThat(unpaid()).isEmpty();
  }

  @Test
  void 받지_못한_돈은_받을_금액을_알리고_받고_나면_사라진다() {
    Account closed = saveAccount(customer.getCustomerId(), "0");
    setStatus(closed, "CLOSED");
    Long interestOnly = saveInterestOnly(account);
    Long closedAccount = saveMatured(closed);
    Long waitingForBatch = saveMatured(account);

    assertThat(unpaid())
        .extracting(
            row ->
                row.path("contractNumber").asText() + " " + row.path("receivableAmount").asText())
        .containsExactly(interestOnly + " 1000000.00", closedAccount + " 1025380.00");
    assertThat(contractOf(interestOnly).path("payoutIssue").asText()).isEqualTo("UNPAID");
    assertThat(contractOf(closedAccount).path("accountStatus").asText()).isEqualTo("CLOSED");
    assertThat(contractOf(waitingForBatch).path("payoutIssue").isNull()).isTrue();

    receiveUnpaid(session, interestOnly, account.getAccountNumber(), key());

    assertThat(unpaid()).hasSize(1);
    JsonNode received = contractOf(interestOnly);
    assertThat(received.path("payoutIssue").isNull()).isTrue();
    assertThat(received.path("payout").path("grossInterest").isNull()).isTrue();
    assertThat(received.path("payout").path("totalAmount").asText()).isEqualTo("1000000.00");
  }

  @Test
  void 지급을_보류한_계약은_금액을_주지_않고_받지_못한_돈에서도_뺀다() {
    Long active = saveContract(account, "1000000");
    Long matured = saveInterestOnly(account);
    removeSubscriptionPayment(active);
    removeSubscriptionPayment(matured);

    assertThat(List.of(contractOf(active), contractOf(matured)))
        .allSatisfy(
            contract -> {
              assertThat(contract.path("payoutIssue").asText()).isEqualTo("ON_HOLD");
              assertThat(contract.path("receivableAmount").isNull()).isTrue();
            });
    assertThat(unpaid()).isEmpty();
  }

  @Test
  void 목록의_뒤쪽에_있는_계약도_받지_못한_돈에_나온다() {
    IntStream.range(0, 20).forEach(i -> saveContract(account, "1000"));
    Long last = saveInterestOnly(account);

    assertThat(contracts(0)).extracting(this::numberOf).doesNotContain(last);
    assertThat(unpaid()).extracting(this::numberOf).containsExactly(last);
  }

  @Test
  void 다른_고객의_받지_못한_돈은_볼_수_없다() throws Exception {
    saveInterestOnly(account);
    Session stranger = loginCustomer(saveCustomer(KycGrade.GENERAL));

    assertThat(send(get(contractsUrl() + "/unpaid"), stranger).code())
        .isEqualTo("403 COMMON_003_FORBIDDEN");
  }

  @Test
  void 계약이_늘어도_조회하는_SQL의_수는_그대로다() {
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    boolean enabled = statistics.isStatisticsEnabled();
    statistics.setStatisticsEnabled(true);
    try {
      saveContract(account, "1000");
      saveMaturedAndReceive();
      long few = statementsFor(statistics);
      IntStream.range(0, 8)
          .forEach(
              i -> {
                saveContract(saveAccount(customer.getCustomerId(), "0"), "1000");
                saveMaturedAndReceive();
              });

      assertThat(statementsFor(statistics)).isEqualTo(few);
      assertThat(contracts(0)).hasSize(18);
    } finally {
      statistics.setStatisticsEnabled(enabled);
    }
  }

  private long statementsFor(Statistics statistics) {
    long before = statistics.getPrepareStatementCount();
    contracts(0);
    return statistics.getPrepareStatementCount() - before;
  }

  private void saveMaturedAndReceive() {
    receiveUnpaid(session, saveInterestOnly(account), account.getAccountNumber(), key());
  }

  /** 예전 만기 배치가 이자만 주고 끝낸 계약. 가입 조건도 남아 있지 않다. */
  private Long saveInterestOnly(Account account) {
    Long contractId = saveMatured(account);
    jdbcTemplate.update(
        "update product_contracts set status = 'MATURED', interest_rate = null,"
            + " contract_period_months = null, early_termination_rule = null where contract_id = ?",
        contractId);
    return contractId;
  }

  private Long saveMatured(Account account) {
    return saveContract(
        account, "1000000", "2025-07-21T15:00:00+09:00", "2026-07-21T15:00:00+09:00");
  }

  private String productOf(Long contractId) {
    return jdbcTemplate.queryForObject(
        "select product_code from product_contracts where contract_id = ?",
        String.class,
        contractId);
  }

  private String ratesOf(String productCode) {
    JsonNode product =
        rows(send(get("/api/v1/products?size=1000"), session).data().path("content")).stream()
            .filter(row -> row.path("productCode").asText().equals(productCode))
            .findFirst()
            .orElseThrow();
    return product.path("interestTaxRate").asText()
        + " "
        + product.path("earlyTerminationRates").toString().replace('"', '\'');
  }

  private String contractsUrl() {
    return "/api/v1/customers/" + customer.getCustomerId() + "/contracts";
  }

  private List<JsonNode> contracts(int page) {
    return rows(
        send(get(contractsUrl() + "?size=20&page=" + page), session).data().path("content"));
  }

  private JsonNode contractOf(Long contractId) {
    return contracts(0).stream()
        .filter(row -> numberOf(row).equals(contractId))
        .findFirst()
        .orElseThrow();
  }

  private List<JsonNode> unpaid() {
    return rows(send(get(contractsUrl() + "/unpaid"), session).data());
  }

  private Long numberOf(JsonNode contract) {
    return contract.path("contractNumber").asLong();
  }

  private static List<JsonNode> rows(JsonNode array) {
    return StreamSupport.stream(array.spliterator(), false).toList();
  }
}
