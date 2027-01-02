package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.batch.closing.DailyClosingService;
import com.jbank.batch.closing.DailyClosingTasklet;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** 일마감의 조회 API와 요약(REQ-13~16). 마감은 실제 마감 서비스로 만든다. */
@TestPropertySource(properties = "jbank.operator.demo-login=true")
class AdminAccountingIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String CLOSINGS = "/api/v1/admin/daily-closings";
  private static final String SUMMARY = "/api/v1/admin/summary";
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final String D0 = "2026-11-02";
  private static final String D1 = "2026-11-03";
  private static final List<String> ACCOUNTS =
      List.of(
          "CASH",
          "DEMAND_DEPOSIT",
          "TRANSFER_CLEARING",
          "TIME_DEPOSIT",
          "WITHHOLDING_TAX",
          "INTEREST_EXPENSE",
          "UNPAID_PRINCIPAL",
          "RETAINED_EARNINGS",
          "SUSPENSE");

  @Autowired private DailyClosingService closingService;

  private Session viewer;
  private Customer customer;
  private Account a;
  private Account b;

  @BeforeEach
  void openBooks() throws Exception {
    clearBooks();
    open(D0 + "T12:00:00+09:00");
    customer = saveCustomer(KycGrade.GENERAL);
    a = saveAccount(customer.getCustomerId(), "0");
    b = saveAccount(customer.getCustomerId(), "0");
    viewer = operator(OperatorRole.VIEWER);
  }

  /** 다른 시험이 쓰는 DB이므로 오늘 시작한 빈 장부로 돌려놓는다. */
  @AfterEach
  void restoreBooks() {
    clearBooks();
    open(LocalDate.now(KST) + "T00:00:00+09:00");
  }

  @Test
  void 계정마다_나눠_받은_내역의_합이_일계표와_같다() throws Exception {
    // 같은 시각의 줄이 쪽의 경계에 걸려도 빠지거나 겹치지 않아야 한다.
    for (int i = 0; i < 7; i++) {
      post("DEPOSIT", null, a, "100", D0 + "T13:00:00+09:00", "CASH");
    }
    post("WITHDRAWAL", a, null, "30", D0 + "T13:00:00.000001+09:00", "CASH");
    post("SUBSCRIPTION", a, null, "50", D0 + "T14:00:00+09:00", "TIME_DEPOSIT");
    transfer("20", D0 + "T15:00:00+09:00", D0 + "T15:00:01+09:00");
    close(D0);
    // 마감한 구간의 시각으로 뒤늦게 들어왔다. 앞 마감의 내역에는 나오지 않는다.
    post("DEPOSIT", null, a, "5", D0 + "T13:00:00+09:00", "CASH");
    post("INTEREST", null, a, "7", D1 + "T01:00:00+09:00", "INTEREST_EXPENSE");
    close(D1);

    for (String date : List.of(D0, D1)) {
      JsonNode detail = ok(viewer, get(CLOSINGS + "/" + idOf(date)));
      assertThat(detail.path("balances"))
          .extracting(row -> row.path("account").asText())
          .containsExactlyElementsOf(ACCOUNTS);
      for (JsonNode balance : detail.path("balances")) {
        String account = balance.path("account").asText();
        List<JsonNode> entries = allEntries(date, account);
        assertThat(sum(entries, "DEBIT"))
            .as(date + account)
            .isEqualByComparingTo(balance.path("debitTotal").asText());
        assertThat(sum(entries, "CREDIT"))
            .as(date + account)
            .isEqualByComparingTo(balance.path("creditTotal").asText());
        assertThat(
                new HashSet<>(entries.stream().map(row -> row.path("entryId").asText()).toList()))
            .hasSameSizeAs(entries);
        assertThat(entries)
            .extracting(row -> row.path("occurredAt").asText())
            .isSortedAccordingTo(
                (x, y) ->
                    java.time.OffsetDateTime.parse(y).compareTo(java.time.OffsetDateTime.parse(x)));
      }
    }
    assertThat(allEntries(D0, "CASH")).hasSize(8).noneMatch(row -> row.path("late").asBoolean());
    assertThat(allEntries(D1, "CASH"))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.path("late").asBoolean()).isTrue();
              assertThat(row.path("amount").asText()).isEqualTo("5.00");
              assertThat(row.path("transactionType").asText()).isEqualTo("DEPOSIT");
            });
    JsonNode detail = ok(viewer, get(CLOSINGS + "/" + idOf(D1)));
    assertThat(detail.at("/closing/lateEntryCount").asInt()).isEqualTo(2);
    assertThat(detail.path("lateEntries"))
        .extracting(
            row ->
                row.path("account").asText()
                    + " "
                    + row.path("entryType").asText()
                    + " "
                    + row.path("amount").asText())
        .containsExactly("CASH DEBIT 5.00", "DEMAND_DEPOSIT CREDIT 5.00");
  }

  @Test
  void 목록은_최신순이고_기초잔액과_같은_날의_마감이_따로_나온다() throws Exception {
    close(D1);

    JsonNode first = ok(viewer, get(CLOSINGS).param("size", "2"));
    JsonNode second =
        ok(
            viewer,
            get(CLOSINGS).param("size", "2").param("cursor", first.path("nextCursor").asText()));

    List<String> rows = new ArrayList<>();
    for (JsonNode page : List.of(first, second)) {
      page.path("content")
          .forEach(
              row ->
                  rows.add(
                      row.path("type").asText()
                          + " "
                          + row.path("date").asText()
                          + " "
                          + row.path("status").asText()));
    }
    assertThat(rows)
        .containsExactly(
            "DAILY " + D1 + " CLOSED", "DAILY " + D0 + " CLOSED", "OPENING " + D0 + " CLOSED");
    assertThat(second.path("nextCursor").isNull()).isTrue();
    JsonNode opening = second.path("content").path(0);
    assertThat(opening.path("periodStart").isNull()).isTrue();
    String path = CLOSINGS + "/" + opening.path("closingId").asText();
    assertThat(ok(viewer, get(path)).path("balances")).hasSize(ACCOUNTS.size());
    assertThat(ok(viewer, get(path + "/accounts/CASH/entries")).path("content")).isEmpty();
  }

  @Test
  void 세금을_뗀_이자가_예수금의_내역에_나오고_계정이_늘기_전의_마감도_열린다() throws Exception {
    post("DEPOSIT", null, a, "100", D0 + "T13:00:00+09:00", "CASH");
    close(D0);
    // 예수금 계정이 없던 버전이 마감한 모양
    jdbcTemplate.update(
        "delete from daily_closing_balances where account_code = 'WITHHOLDING_TAX'");
    Long interest = post("INTEREST", null, a, "90", D1 + "T13:00:00+09:00", "INTEREST_EXPENSE");
    withhold(interest, 10);
    close(D1);

    assertThat(ok(viewer, get(CLOSINGS + "/" + idOf(D0))).path("balances"))
        .hasSize(ACCOUNTS.size() - 1);
    assertThat(allEntries(D0, "WITHHOLDING_TAX")).isEmpty();
    assertThat(ok(viewer, get(CLOSINGS + "/" + idOf(D1))).path("balances"))
        .filteredOn(row -> row.path("account").asText().equals("WITHHOLDING_TAX"))
        .singleElement()
        .satisfies(row -> assertThat(row.path("closingBalance").asText()).isEqualTo("10.00"));
    assertThat(allEntries(D1, "WITHHOLDING_TAX"))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(row.path("transactionId").asText()).isEqualTo(interest.toString());
              assertThat(row.path("transactionType").asText()).isEqualTo("INTEREST");
              assertThat(row.path("entryType").asText()).isEqualTo("CREDIT");
              assertThat(row.path("amount").asText()).isEqualTo("10.00");
            });
  }

  @Test
  void 막힌_날은_이유와_어긋난_거래를_주고_내역은_비어_있다() throws Exception {
    Long broken = post("DEPOSIT", null, a, "100", D0 + "T13:00:00+09:00", null);
    assertThatThrownBy(() -> close(D0)).isInstanceOf(IllegalStateException.class);
    String path = CLOSINGS + "/" + idOf(D0);

    JsonNode detail = ok(viewer, get(path));

    assertThat(detail.at("/closing/status").asText()).isEqualTo("BLOCKED");
    assertThat(detail.at("/closing/blockedReason").asText()).isEqualTo("MISMATCHED_ENTRIES");
    assertThat(detail.at("/closing/mismatchCount").asInt()).isEqualTo(1);
    assertThat(detail.path("mismatches")).hasSize(1);
    JsonNode mismatch = detail.path("mismatches").path(0);
    assertThat(mismatch.path("transactionId").asText()).isEqualTo(broken.toString());
    assertThat(mismatch.path("transactionType").asText()).isEqualTo("DEPOSIT");
    assertThat(mismatch.path("amount").asText()).isEqualTo("100.00");
    assertThat(mismatch.path("reason").asText()).isEqualTo("MISSING_BANK_ENTRY");
    assertThat(ok(viewer, get(path + "/accounts/DEMAND_DEPOSIT/entries")).path("content"))
        .isEmpty();
    assertThat(ok(viewer, get(SUMMARY)).path("dailyClosing").asText()).isEqualTo("BLOCKED");
  }

  // 처음 백여 건만 보여주지만 몇 건인지는 정확히 알려준다.
  @Test
  void 늦은_기록은_100건까지_주고_전체_수를_알린다() throws Exception {
    close(D0);
    for (int i = 0; i < 51; i++) {
      post("DEPOSIT", null, a, "1", D0 + "T13:00:00+09:00", "CASH");
    }
    close(D1);

    JsonNode detail = ok(viewer, get(CLOSINGS + "/" + idOf(D1)));

    assertThat(detail.path("lateEntries")).hasSize(100);
    assertThat(detail.at("/closing/lateEntryCount").asInt()).isEqualTo(102);
    assertThat(allEntries(D1, "CASH")).hasSize(51);
  }

  @Test
  void 없는_번호는_404이고_틀린_값은_400이다() throws Exception {
    close(D0);
    String path = CLOSINGS + "/" + idOf(D0);
    for (String missing : List.of("/999999999", "/999999999/accounts/CASH/entries")) {
      assertThat(outcome(viewer, get(CLOSINGS + missing)))
          .as(missing)
          .isEqualTo("404 COMMON_004_NOT_FOUND");
    }
    for (String wrong :
        List.of(
            CLOSINGS + "/abc",
            CLOSINGS + "?size=0",
            CLOSINGS + "?size=101",
            CLOSINGS + "?cursor=%21%21",
            path + "/accounts/MARK/entries",
            path + "/accounts/CASH/entries?size=101",
            path + "/accounts/CASH/entries?cursor=MTIz")) {
      assertThat(outcome(viewer, get(java.net.URI.create(wrong))))
          .as(wrong)
          .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
  }

  @Test
  void 응답에_계좌번호와_이름이_없고_체험_계정도_본다() throws Exception {
    post("DEPOSIT", null, a, "100", D0 + "T13:00:00+09:00", "CASH");
    close(D0);
    resetDemoLimits();
    Session demo = demo();
    String path = CLOSINGS + "/" + idOf(D0);

    for (Session session : List.of(viewer, demo)) {
      for (String url : List.of(CLOSINGS, path, path + "/accounts/DEMAND_DEPOSIT/entries")) {
        assertThat(ok(session, get(url)).toString())
            .doesNotContain(
                a.getAccountNumber(), customer.getName(), customer.getLoginId(), "accountId");
      }
    }
  }

  @Test
  void 요약은_정상과_밀림과_막힘을_구분한다() throws Exception {
    LocalDate today = LocalDate.now(KST);
    // 적용한 날에는 마감할 날이 아직 없다.
    clearBooks();
    open(today + "T00:00:00+09:00");
    assertThat(closingState()).isEqualTo("OK");

    // 어제 적용했고 아직 어제를 마감하지 않았다.
    clearBooks();
    open(today.minusDays(1) + "T09:00:00+09:00");
    assertThat(closingState()).isEqualTo("BEHIND");
    jdbcTemplate.update(
        "insert into daily_closings (closing_type, closing_date, status, period_start, period_end,"
            + " snapshot, finished_at) values ('DAILY', ?, 'CLOSED', now(), now() + interval '1 second',"
            + " pg_current_snapshot(), now())",
        today.minusDays(1));
    assertThat(closingState()).isEqualTo("OK");
  }

  private String closingState() throws Exception {
    return ok(viewer, get(SUMMARY)).path("dailyClosing").asText();
  }

  private List<JsonNode> allEntries(String date, String account) throws Exception {
    List<JsonNode> entries = new ArrayList<>();
    String cursor = "";
    while (cursor != null) {
      JsonNode page =
          ok(
              viewer,
              get(CLOSINGS + "/" + idOf(date) + "/accounts/" + account + "/entries")
                  .param("size", "3")
                  .param("cursor", cursor));
      page.path("content").forEach(entries::add);
      cursor = page.path("nextCursor").isNull() ? null : page.path("nextCursor").asText();
    }
    return entries;
  }

  /** 고객에게 세후로 입금한 이자에 세금의 기록을 붙인다. */
  private void withhold(Long interestId, int tax) {
    jdbcTemplate.update(
        "update gl_entries set amount = amount + ? where transaction_id = ?", tax, interestId);
    jdbcTemplate.update(
        "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
            + " select transaction_id, 'WITHHOLDING_TAX', 'CREDIT', ?, occurred_at from gl_entries"
            + " where transaction_id = ?",
        tax,
        interestId);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount,"
            + " contract_period_months) values ('tax-entry', '예수금 내역 검증용', 0.03, 1, 12)"
            + " on conflict do nothing");
    Long principalId =
        post("MATURITY_PRINCIPAL", null, a, "1", D1 + "T13:00:00+09:00", "TIME_DEPOSIT");
    jdbcTemplate.update(
        "with contract as (insert into product_contracts (customer_id, product_code, account_id,"
            + " subscription_amount, subscribed_at, maturity_at, status)"
            + " values (?, 'tax-entry', ?, 1, now(), now(), 'MATURED') returning contract_id)"
            + " insert into contract_payouts (contract_id, payout_type, principal, applied_rate, held_days,"
            + " gross_interest, income_tax, local_income_tax, account_id, paid_at,"
            + " principal_transaction_id, interest_transaction_id)"
            + " select contract_id, 'MATURITY', 1, 0.03, 365, 100, ?, 0, ?, now(), ?, ? from contract",
        a.getCustomerId(),
        a.getAccountId(),
        tax,
        a.getAccountId(),
        principalId,
        interestId);
  }

  private static BigDecimal sum(List<JsonNode> entries, String entryType) {
    return entries.stream()
        .filter(row -> row.path("entryType").asText().equals(entryType))
        .map(row -> new BigDecimal(row.path("amount").asText()))
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private Long idOf(String date) {
    return jdbcTemplate.queryForObject(
        "select closing_id from daily_closings where closing_type = 'DAILY' and closing_date = ?::date",
        Long.class,
        date);
  }

  private void close(String date) {
    new DailyClosingTasklet(closingService, LocalDate.parse(date), Clock.systemUTC())
        .execute(null, null);
  }

  private void clearBooks() {
    jdbcTemplate.execute("truncate transactions, product_contracts, daily_closings cascade");
  }

  private void open(String at) {
    jdbcTemplate.update(
        """
        with opening as (
            insert into daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
            values ('OPENING', (?::timestamptz at time zone 'Asia/Seoul')::date, 'CLOSED', ?::timestamptz,
                pg_current_snapshot(), now())
            returning closing_id)
        insert into daily_closing_balances
        select closing_id, account, 0, 0, 0, 0 from opening, unnest(string_to_array(?, ',')) account
        """,
        at,
        at,
        String.join(",", ACCOUNTS));
  }

  /** 거래와 고객 원장, 은행 쪽 기록을 남긴다. account가 null이면 은행 쪽 기록을 남기지 않는다. */
  private Long post(
      String type, Account from, Account to, String amount, String at, String account) {
    Long transactionId =
        jdbcTemplate.queryForObject(
            "insert into transactions (transaction_type, from_account_id, to_account_id, amount,"
                + " idempotency_key, status, processed_at)"
                + " values (?, ?, ?, ?::numeric, ?, 'COMPLETED', ?::timestamptz) returning transaction_id",
            Long.class,
            type,
            from == null ? null : from.getAccountId(),
            to == null ? null : to.getAccountId(),
            amount,
            UUID.randomUUID().toString(),
            at);
    ledger(transactionId, from == null ? to : from, from == null ? "CREDIT" : "DEBIT", amount, at);
    if (account != null) {
      jdbcTemplate.update(
          "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
              + " values (?, ?, ?, ?::numeric, ?::timestamptz)",
          transactionId,
          account,
          from == null ? "DEBIT" : "CREDIT",
          amount,
          at);
    }
    return transactionId;
  }

  private void transfer(String amount, String sentAt, String appliedAt) {
    Long transactionId = post("TRANSFER", a, b, amount, sentAt, null);
    jdbcTemplate.update(
        "insert into pending_credits (transaction_id, account_id, amount, applied_at)"
            + " values (?, ?, ?::numeric, ?::timestamptz)",
        transactionId,
        b.getAccountId(),
        amount,
        appliedAt);
    ledger(transactionId, b, "CREDIT", amount, appliedAt);
  }

  private void ledger(
      Long transactionId, Account account, String entryType, String amount, String at) {
    jdbcTemplate.update(
        "insert into ledger_entries (account_id, transaction_id, entry_type, amount,"
            + " balance_after_snapshot, occurred_at) values (?, ?, ?, ?::numeric, 0, ?::timestamptz)",
        account.getAccountId(),
        transactionId,
        entryType,
        amount,
        at);
  }
}
