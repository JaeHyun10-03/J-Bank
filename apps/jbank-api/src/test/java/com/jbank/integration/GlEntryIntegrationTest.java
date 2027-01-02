package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.ledger.domain.GlEntry;
import com.jbank.testsupport.Race;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 입금·출금·가입·만기·이자가 은행 쪽 기록을 고객 원장과 함께 남기는지(REQ-01, REQ-02). */
class GlEntryIntegrationTest extends AbstractAccountingIntegrationTest {

  @Autowired private EntityManager entityManager;
  @Autowired private PlatformTransactionManager transactionManager;

  @AfterEach
  void restoreBankEntries() {
    jdbc.execute("alter table gl_entries drop constraint if exists force_failure");
  }

  /** 고객 원장은 저장되고 은행 쪽 기록만 DB가 거절하는 상태. */
  private void breakBankEntries() {
    jdbc.execute(
        "alter table gl_entries add constraint force_failure check (gl_entry_id < 0) not valid");
  }

  @Test
  void 거래마다_분개_표대로_상대_계정에_한_줄이_남는다() throws Exception {
    Account account = saveAccount();
    deposit(account, "1000000");
    withdraw(account, "30000");
    Long contractId = subscribe(account, "500000");
    payMaturity(contractId);

    assertThat(entriesOf(account))
        .containsExactly(
            "DEPOSIT CREDIT -> CASH DEBIT 1000000.00",
            "WITHDRAWAL DEBIT -> CASH CREDIT 30000.00",
            "SUBSCRIPTION DEBIT -> TIME_DEPOSIT CREDIT 500000.00",
            "MATURITY_PRINCIPAL CREDIT -> TIME_DEPOSIT DEBIT 500000.00",
            "INTEREST CREDIT -> INTEREST_EXPENSE DEBIT 15000.00",
            "INTEREST CREDIT -> WITHHOLDING_TAX CREDIT 2310.00");
  }

  @Test
  void 금액과_시각이_고객_원장과_같다() {
    Account account = saveAccount();
    deposit(account, "1234.56");

    assertThat(
            jdbc.queryForObject(
                "select count(*) from ledger_entries le join gl_entries gl using (transaction_id)"
                    + " where le.account_id = ? and le.amount = gl.amount"
                    + " and le.occurred_at = gl.occurred_at",
                Long.class,
                account.getAccountId()))
        .isEqualTo(1);
  }

  @Test
  void 이체에는_은행_쪽_기록이_없다() {
    Account from = saveAccount();
    Account to = saveAccount();
    deposit(from, "10000");
    Long transactionId = transfer(from, to, "4000");
    apply(to);

    assertThat(
            jdbc.queryForObject(
                "select count(*) from gl_entries where transaction_id = ?",
                Long.class,
                transactionId))
        .isZero();
  }

  @Test
  void 이자가_0원이면_이자_거래도_기록도_없다() throws Exception {
    Account account = saveAccount();
    deposit(account, "10");
    payMaturity(subscribe(account, "10"));

    assertThat(entriesOf(account))
        .containsExactly(
            "DEPOSIT CREDIT -> CASH DEBIT 10.00",
            "SUBSCRIPTION DEBIT -> TIME_DEPOSIT CREDIT 10.00",
            "MATURITY_PRINCIPAL CREDIT -> TIME_DEPOSIT DEBIT 10.00");
  }

  @Test
  void 은행_쪽_기록을_저장하지_못하면_거래_전체가_되돌아간다() {
    Account account = saveAccount();
    deposit(account, "100000");
    String before = stateOf(account);
    breakBankEntries();

    assertThatThrownBy(() -> deposit(account, "1000")).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> withdraw(account, "1000")).isInstanceOf(RuntimeException.class);
    assertThatThrownBy(() -> subscribe(account, "1000")).isInstanceOf(RuntimeException.class);

    assertThat(stateOf(account)).isEqualTo(before);
  }

  @Test
  void 만기_지급도_은행_쪽_기록을_저장하지_못하면_되돌아간다() {
    Account account = saveAccount();
    deposit(account, "100000");
    Long contractId = subscribe(account, "50000");
    String before = stateOf(account);
    breakBankEntries();

    assertThatThrownBy(() -> payMaturity(contractId)).isInstanceOf(AssertionError.class);

    assertThat(stateOf(account)).isEqualTo(before);
    // 남겨 두면 다음 시험의 만기 배치가 함께 지급한다.
    jdbc.update(
        "update product_contracts set maturity_at = now() + interval '1 year' where contract_id = ?",
        contractId);
  }

  @Test
  void 같은_키로_다시_보내거나_동시에_보내도_한_줄만_남는다() throws Exception {
    Account account = saveAccount();
    String key = key();
    Callable<String> request =
        () ->
            depositService
                .deposit(
                    account.getAccountId(), new BigDecimal("700"), key, account.getCustomerId())
                .transactionId();

    List<String> results = Race.run(Collections.nCopies(10, request));
    results.add(request.call());

    assertThat(results.stream().distinct()).hasSize(1);
    assertThat(entriesOf(account)).containsExactly("DEPOSIT CREDIT -> CASH DEBIT 700.00");
  }

  @Test
  void 한_거래에_두_번째_줄은_DB가_거절한다() {
    Account account = saveAccount();
    deposit(account, "500");

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
                        + " select transaction_id, 'CASH', 'DEBIT', 500, now() from ledger_entries"
                        + " where account_id = ?",
                    account.getAccountId()))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  @Test
  void 이자에는_예수금_한_줄까지만_더_받는다() throws Exception {
    Account account = saveAccount();
    deposit(account, "1000000");
    payMaturity(subscribe(account, "1000000"));
    Long interestId =
        jdbc.queryForObject(
            "select transaction_id from transactions where to_account_id = ? and transaction_type = 'INTEREST'",
            Long.class,
            account.getAccountId());

    // 이자비용과 예수금이 이미 한 줄씩 있다.
    for (String code : List.of("WITHHOLDING_TAX", "INTEREST_EXPENSE", "CASH")) {
      assertThatThrownBy(
              () ->
                  jdbc.update(
                      "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
                          + " values (?, ?, 'CREDIT', 1, now())",
                      interestId,
                      code))
          .as(code)
          .isInstanceOf(DataIntegrityViolationException.class);
    }
  }

  @Test
  void 애플리케이션에서는_고치거나_지울_수_없다() {
    Account account = saveAccount();
    deposit(account, "500");
    Long glEntryId =
        jdbc.queryForObject(
            "select gl_entry_id from gl_entries join ledger_entries using (transaction_id)"
                + " where account_id = ?",
            Long.class,
            account.getAccountId());
    // 값을 바꾸는 메서드가 없어 필드를 직접 바꾼다. 나중에 메서드가 생겨도 저장되지 않아야 한다.
    Consumer<GlEntry> update =
        entry -> ReflectionTestUtils.setField(entry, "amount", new BigDecimal("999"));

    for (Consumer<GlEntry> change : List.of(update, entityManager::remove)) {
      assertThatThrownBy(
              () ->
                  new TransactionTemplate(transactionManager)
                      .executeWithoutResult(
                          status -> {
                            change.accept(entityManager.find(GlEntry.class, glEntryId));
                            entityManager.flush();
                          }))
          .hasStackTraceContaining("UnsupportedOperationException");
    }
    assertThat(entriesOf(account)).containsExactly("DEPOSIT CREDIT -> CASH DEBIT 500.00");
  }

  private List<String> entriesOf(Account account) {
    return jdbc.queryForList(
        "select t.transaction_type || ' ' || le.entry_type || ' -> ' || gl.account_code || ' '"
            + " || gl.entry_type || ' ' || gl.amount"
            + " from ledger_entries le join transactions t using (transaction_id)"
            + " join gl_entries gl using (transaction_id)"
            + " where le.account_id = ? order by le.entry_id, gl.gl_entry_id",
        String.class,
        account.getAccountId());
  }

  /** 잔액과 거래·원장·은행 쪽 기록·계약의 건수, 계약 상태. */
  private String stateOf(Account account) {
    return jdbc.queryForObject(
        """
        select concat_ws('|',
            (select current_balance_cache from accounts where account_id = a.id),
            (select count(*) from transactions where a.id in (from_account_id, to_account_id)),
            (select count(*) from ledger_entries where account_id = a.id),
            (select count(*) from gl_entries gl join ledger_entries le using (transaction_id) where le.account_id = a.id),
            (select string_agg(status, ',') from product_contracts where account_id = a.id))
        from (select ?::bigint as id) a
        """,
        String.class,
        account.getAccountId());
  }
}
