package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/** 거래 10만 건에서 거래내역·최근 받는 계좌·원장 조회가 전체를 훑지 않는지 실행 계획으로 확인한다. SQL은 Hibernate가 만드는 것과 같은 조건으로 적었다. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RecipientQueryPlanIntegrationTest extends AbstractRoleIntegrationTest {

  private static final int CUSTOMERS = 500;
  private static final int TRANSACTIONS = 100_000;

  @BeforeAll
  void createDatabase() throws Exception {
    // 시험 DB와 섞이지 않게 같은 스키마의 빈 사본을 쓴다.
    assertThat(
            POSTGRES
                .execInContainer(
                    "sh",
                    "-c",
                    ("createdb -U %1$s plans && pg_dump -U %1$s -s %2$s | psql -q -U %1$s plans")
                        .formatted(POSTGRES.getUsername(), POSTGRES.getDatabaseName()))
                .getExitCode())
        .isZero();
    psql(
        """
        insert into customers (customer_id, name, login_id, password_hash, resident_reg_no_encrypted,
            resident_reg_no_hash, birth_date, phone_encrypted, identity_verification_method,
            identity_verified_at, kyc_grade, aml_risk_level, status, created_at, updated_at)
        select n, '고객', 'u' || n, 'x', 'x', 'h' || n, '1990-01-01', 'x', 'FACE_TO_FACE', now(),
            'GENERAL', 'LOW', 'ACTIVE', now(), now()
        from generate_series(1, %1$d) n;
        insert into accounts (account_id, account_number, customer_id, account_type, status,
            current_balance_cache, hold_amount, opened_at, created_at, updated_at)
        select n, 'A' || n, n, 'CHECKING', 'ACTIVE', 0, 0, now(), now(), now()
        from generate_series(1, %1$d) n;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id,
            amount, idempotency_key, status, processed_at, created_at)
        select n, 'TRANSFER', 1 + n %% %1$d, 1 + (n + 1 + n / %1$d) %% %1$d, 1, 'k' || n,
            case when n %% 50 = 0 then 'CANCELLED' when n %% 50 = 1 then 'PENDING_OTP'
              else 'COMPLETED' end, now(), now()
        from generate_series(1, %2$d) n
        where 1 + n %% %1$d <> 1 + (n + 1 + n / %1$d) %% %1$d;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount,
            balance_after_snapshot, occurred_at)
        select from_account_id, transaction_id, 'DEBIT', 1, 0, now() from transactions
        union all
        select to_account_id, transaction_id, 'CREDIT', 1, 0, now() from transactions;
        analyze;
        """
            .formatted(CUSTOMERS, TRANSACTIONS));
  }

  @Test
  void 거래내역은_거래와_입금대기를_전체로_훑지_않는다() throws Exception {
    assertIndexed(
        """
        select t.* from transactions t
        where (t.from_account_id = 7 or (t.to_account_id = 7 and t.status = 'COMPLETED'))
          and not exists (select 1 from pending_credits p
            where p.transaction_id = t.transaction_id and p.account_id = 7 and p.applied_at is null)
        order by t.transaction_id desc offset 0 rows fetch first 20 rows only
        """,
        "transactions");
  }

  @Test
  void 거래내역의_전체_건수도_거래를_전체로_훑지_않는다() throws Exception {
    assertIndexed(
        """
        select count(t.transaction_id) from transactions t
        where (t.from_account_id = 7 or (t.to_account_id = 7 and t.status = 'COMPLETED'))
          and not exists (select 1 from pending_credits p
            where p.transaction_id = t.transaction_id and p.account_id = 7 and p.applied_at is null)
        """,
        "transactions");
  }

  @Test
  void 거래_뒤_잔액은_원장_인덱스로_찾는다() throws Exception {
    assertIndexed(
        """
        select * from ledger_entries
        where account_id = 7 and transaction_id in (6, 506, 1006, 1506, 2006)
        """,
        "ledger_entries");
  }

  @Test
  void 최근_받는_계좌는_거래를_전체로_훑지_않는다() throws Exception {
    assertIndexed(
        """
        select a.account_number, c.name
        from transactions t join accounts a on a.account_id = t.to_account_id
          join customers c on c.customer_id = a.customer_id
        where t.from_account_id in (select own.account_id from accounts own where own.customer_id = 7)
          and t.transaction_type = 'TRANSFER' and t.status = 'COMPLETED'
          and a.customer_id <> 7 and a.status = 'ACTIVE'
        group by a.account_id, a.account_number, c.name
        order by max(t.transaction_id) desc fetch first 5 rows only
        """,
        "transactions");
  }

  private void assertIndexed(String sql, String table) throws Exception {
    String plan = psql("explain (analyze, buffers) " + sql);
    System.out.println(plan); // 증거 로그에 실행 계획을 남긴다
    assertThat(plan).doesNotContain("Seq Scan on " + table);
    assertThat(plan).contains("Index");
  }

  private static String psql(String sql) throws Exception {
    var result =
        POSTGRES.execInContainer(
            List.of(
                    "psql",
                    "-U",
                    POSTGRES.getUsername(),
                    "-d",
                    "plans",
                    "-v",
                    "ON_ERROR_STOP=1",
                    "-c",
                    sql)
                .toArray(String[]::new));
    assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    return result.getStdout();
  }
}
