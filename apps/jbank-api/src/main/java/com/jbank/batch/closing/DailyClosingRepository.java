package com.jbank.batch.closing;

import com.jbank.ledger.domain.ClosingBlockReason;
import com.jbank.ledger.domain.GlAccount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 일마감의 SQL. 하루치를 집합으로 한 번에 비교하고 더하며, 행의 트랜잭션 번호({@code xmin})처럼 JPA가 다루지 않는 값을 쓴다. 거래를 애플리케이션으로 읽어
 * 오지 않으므로 거래가 많아도 메모리가 늘지 않는다.
 */
@Repository
public class DailyClosingRepository {

  /** 저장하는 어긋난 거래의 최대 수. 전체 건수는 따로 남는다. */
  static final int MAX_MISMATCHES = 100;

  /** 늦게 들어온 기록을 찾는 범위. 마감하려는 구간의 시작에서 이만큼 전까지 본다. */
  public static final int LATE_LOOKBACK_DAYS = 7;

  /** 마지막으로 마감한 구간. 기초잔액일 수도 있다. */
  record LastClosing(
      long closingId, boolean opening, LocalDate date, OffsetDateTime periodEnd, String snapshot) {}

  private final JdbcClient jdbcClient;

  DailyClosingRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /** 마감을 한 번에 하나만 하게 한다. 잠금을 기다린 뒤에 스냅샷이 정해지므로 앞 마감의 결과를 본다. 조회는 막지 않는다. */
  void lock() {
    // 하루에 한 번 도는 쿼리라 컴파일하는 시간이 아끼는 시간보다 길다. 이 트랜잭션에서만 끈다.
    jdbcClient.sql("set local jit = off").update();
    jdbcClient.sql("lock table daily_closings in share row exclusive mode").update();
  }

  Optional<LastClosing> findLastClosed() {
    return jdbcClient
        .sql(
            """
            select closing_id, closing_type = 'OPENING' as opening, closing_date as date, period_end,
                   snapshot::text as snapshot
            from daily_closings where status = 'CLOSED' order by period_end desc limit 1
            """)
        .query(LastClosing.class)
        .optional();
  }

  /**
   * 앞서 마감한 구간을 그때의 스냅샷으로 다시 더해 저장한 값과 비교한다. 다르면 스냅샷으로 늦은 기록을 가려낼 수 없다. 백업에서 복원하면 행의 트랜잭션 번호가 모두 바뀌어
   * 이미 마감한 거래가 늦은 거래로 보이므로, 그대로 두면 같은 돈을 두 번 더한다. 새 DB의 번호가 더 작으면 반대로 늦은 거래까지 모두 본 것으로 보인다. 저장한
   * 스냅샷이 지금보다 앞선 번호를 알고 있으면 다른 DB의 것이다.
   */
  boolean closedPeriodsChanged(OffsetDateTime start) {
    return jdbcClient
        .sql(
            """
            with closed as materialized (
                select closing_id, closing_type, coalesce(period_start, '-infinity') as period_start,
                       period_end, snapshot
                from daily_closings
                where status = 'CLOSED' and period_end > :lookback
            ), stored as (
                select b.closing_id, b.account_code,
                       case closing_type when 'OPENING' then -b.closing_balance
                            else b.debit_total - b.late_debit_total - b.credit_total + b.late_credit_total
                       end as net
                from closed join daily_closing_balances b using (closing_id)
                -- 기초잔액의 나머지 계정은 은행 쪽 기록이 없던 때의 값이라 다시 더할 수 없다.
                where b.account_code = 'DEMAND_DEPOSIT'
                   -- 이체 미결제는 기록이 따로 없다. 계정을 골라 적으면 새 계정을 빠뜨린 날의 다음 날이 막힌다.
                   or (closing_type = 'DAILY' and b.account_code <> 'TRANSFER_CLEARING')
            ), actual as (
                select c.closing_id, 'DEMAND_DEPOSIT' as account_code, e.net
                from closed c cross join current_transaction now, lateral (
                    select sum(case entry_type when 'DEBIT' then amount else -amount end) as net
                    from ledger_entries le
                    where le.occurred_at >= c.period_start and le.occurred_at < c.period_end
                      and entry_visible_in(le.xmin, c.snapshot, now.xid)) e
                union all
                select c.closing_id, e.account_code, e.net
                from closed c cross join current_transaction now, lateral (
                    select account_code,
                           sum(case entry_type when 'DEBIT' then amount else -amount end) as net
                    from gl_entries gl
                    where gl.occurred_at >= c.period_start and gl.occurred_at < c.period_end
                      and entry_visible_in(gl.xmin, c.snapshot, now.xid)
                    group by account_code) e
            )
            select exists (
                select 1 from stored s full join actual a using (closing_id, account_code)
                where coalesce(s.net, 0) <> coalesce(a.net, 0))
                or exists (select 1 from daily_closings where status = 'CLOSED'
                    and pg_snapshot_xmax(snapshot) > pg_snapshot_xmax(pg_current_snapshot()))
            """)
        .param("lookback", start.minusDays(LATE_LOOKBACK_DAYS))
        .query(Boolean.class)
        .single();
  }

  /** 이번에 마감할 기록을 모은다. 구간 안의 기록과, 앞 마감이 보지 못한 늦은 기록이다. 이후의 비교와 합계는 모두 여기서 한다. */
  void collectEntries(LastClosing last, OffsetDateTime end) {
    jdbcClient
        .sql(
            """
            create temp table closing_entries (
                source varchar(10) not null, entry_id bigint not null, transaction_id bigint not null,
                account_id bigint, account_code varchar(30) not null, entry_type varchar(10) not null,
                amount numeric(19, 2) not null, occurred_at timestamptz not null, late boolean not null
            ) on commit drop
            """)
        .update();
    for (String select :
        List.of(
            "select 'CUSTOMER', entry_id, transaction_id, account_id, 'DEMAND_DEPOSIT', entry_type,"
                + " amount, occurred_at, occurred_at < :start from ledger_entries e, current_transaction now",
            "select 'BANK', gl_entry_id, transaction_id, null, account_code, entry_type,"
                + " amount, occurred_at, occurred_at < :start from gl_entries e, current_transaction now")) {
      jdbcClient
          .sql(
              "insert into closing_entries "
                  + select
                  + """
                     where occurred_at >= :lookback and occurred_at < :end
                       and (occurred_at >= :start or not entry_visible_in(e.xmin, :snapshot::pg_snapshot, now.xid))
                    """)
          .param("start", last.periodEnd())
          .param("lookback", last.periodEnd().minusDays(LATE_LOOKBACK_DAYS))
          .param("end", end)
          .param("snapshot", last.snapshot())
          .update();
    }
    jdbcClient.sql("create index on closing_entries (transaction_id)").update();
    jdbcClient.sql("analyze closing_entries").update();
    // 어긋난 거래를 찾는 비교마다 거래 전체를 읽지 않게, 그 기록들의 거래를 한 번만 골라 둔다.
    jdbcClient
        .sql(
            """
            create temp table closing_transactions on commit drop as
            select transaction_id, transaction_type, idempotency_key, from_account_id, amount
            from transactions where transaction_id in (select transaction_id from closing_entries)
            """)
        .update();
    jdbcClient.sql("analyze closing_transactions").update();
  }

  /** 어긋난 거래를 찾아 임시 표에 모으고 건수를 돌려준다. 한 거래에 이유가 여럿이면 하나만 남긴다. */
  long findMismatches(LastClosing last, OffsetDateTime end) {
    jdbcClient
        .sql(
            """
            create temp table closing_mismatches (
                transaction_id bigint primary key, reason varchar(40) not null) on commit drop
            """)
        .update();
    return jdbcClient
        .sql(
            """
            insert into closing_mismatches
            select distinct on (transaction_id) transaction_id, reason from (
                -- 이체가 아닌 거래: 고객 원장마다 상대가 되는 은행 쪽 기록이 하나 있다. 이자는 예수금 줄이 하나 더 있을 수 있고,
                -- 그 금액은 지급 기록의 세금이다. 기록이 없는 이자(이 표가 생기기 전이나 이전 버전)는 세금을 떼지 않은 것이다.
                select c.transaction_id,
                       case when b.entry_id is null then 'MISSING_BANK_ENTRY'
                            when count(*) over (partition by c.transaction_id) > 1 then 'DUPLICATE_CUSTOMER_ENTRY'
                            when coalesce(w.amount, 0) <> tax.amount or w.entry_type <> c.entry_type
                              or w.occurred_at <> c.occurred_at
                            then 'DIFFERENT_WITHHOLDING_TAX'
                            when b.amount <> c.amount + tax.amount or b.occurred_at <> c.occurred_at
                              or b.entry_type = c.entry_type
                              or b.account_code is distinct from expected_gl_account(t.transaction_type,
                                     t.idempotency_key, t.from_account_id, t.amount, c.entry_type)
                            then 'DIFFERENT_BANK_ENTRY' end as reason
                from closing_entries c
                join closing_transactions t using (transaction_id)
                left join closing_entries b on b.transaction_id = c.transaction_id and b.source = 'BANK'
                    and b.account_code <> 'WITHHOLDING_TAX'
                left join closing_entries w on w.transaction_id = c.transaction_id and w.source = 'BANK'
                    and w.account_code = 'WITHHOLDING_TAX'
                left join contract_payouts p on p.interest_transaction_id = c.transaction_id
                cross join lateral (select coalesce(p.income_tax + p.local_income_tax, 0) as amount) tax
                where c.source = 'CUSTOMER' and t.transaction_type <> 'TRANSFER'
                union all
                select b.transaction_id,
                       case when t.transaction_type = 'TRANSFER' then 'TRANSFER_HAS_BANK_ENTRY'
                            when not exists (select 1 from closing_entries c
                                where c.transaction_id = b.transaction_id and c.source = 'CUSTOMER')
                            then 'MISSING_CUSTOMER_ENTRY' end
                from closing_entries b join closing_transactions t using (transaction_id)
                where b.source = 'BANK'
                union all
                -- 이체: 보낸 계좌의 차변과 입금 대기가 하나씩 있고, 반영했으면 받는 계좌의 대변이 하나 있다.
                -- 차변만 있고 반영 표시가 없는 것은 아직 반영하지 않은 정상이다.
                select c.transaction_id,
                       case when debits.count = 0 then 'TRANSFER_WITHOUT_DEBIT'
                            when p.transaction_id is null then 'TRANSFER_WITHOUT_PENDING_CREDIT'
                            when p.amount <> c.amount then 'TRANSFER_DIFFERENT_AMOUNT'
                            when c.entry_type = 'DEBIT' and (c.account_id <> t.from_account_id or debits.count > 1)
                            then 'TRANSFER_DUPLICATE_ENTRY'
                            when c.entry_type = 'CREDIT' and p.applied_at is null then 'TRANSFER_CREDIT_NOT_MARKED'
                            when c.entry_type = 'CREDIT' and (c.account_id <> p.account_id or (
                                select count(*) from ledger_entries x
                                where x.account_id = p.account_id and x.transaction_id = c.transaction_id
                                  and x.entry_type = 'CREDIT') > 1)
                            then 'TRANSFER_DUPLICATE_ENTRY' end
                from closing_entries c
                join closing_transactions t using (transaction_id)
                left join pending_credits p using (transaction_id)
                cross join lateral (
                    select count(*) from ledger_entries x
                    where x.account_id = t.from_account_id and x.transaction_id = c.transaction_id
                      and x.entry_type = 'DEBIT') debits
                where c.source = 'CUSTOMER' and t.transaction_type = 'TRANSFER'
                union all
                -- 기준이 될 원장이 없는 거래는 위에서 보이지 않는다. 거래의 처리 시각으로 찾는다.
                -- not exists로 쓰면 원장 전체를 읽어 해시로 묶는 계획이 나온다. 세는 것으로 적어 거래마다 인덱스로 찾게 한다.
                select t.transaction_id,
                       case t.transaction_type when 'TRANSFER' then 'TRANSFER_WITHOUT_DEBIT'
                            else 'MISSING_CUSTOMER_ENTRY' end
                from (
                    -- offset 0이 없으면 앞선 7일의 거래까지 모두 원장을 센 뒤에 걸러 낸다.
                    select t.* from transactions t, current_transaction now
                    where t.status = 'COMPLETED' and t.processed_at >= :lookback and t.processed_at < :end
                      and (t.processed_at >= :start
                          or not entry_visible_in(t.xmin, :snapshot::pg_snapshot, now.xid))
                    offset 0) t
                where (select count(*) from ledger_entries x
                      where x.account_id = coalesce(t.from_account_id, t.to_account_id)
                        and x.transaction_id = t.transaction_id
                        and (t.transaction_type <> 'TRANSFER' or x.entry_type = 'DEBIT')) = 0
                union all
                -- 반영했다는 표시만 있는 입금. 반영 시각이 속한 날에서 찾는다.
                select p.transaction_id, 'TRANSFER_WITHOUT_CREDIT'
                from (
                    select p.* from pending_credits p, current_transaction now
                    where p.applied_at >= :lookback and p.applied_at < :end
                      and (p.applied_at >= :start
                          or not entry_visible_in(p.xmin, :snapshot::pg_snapshot, now.xid))
                    offset 0) p
                where (select count(*) from ledger_entries x
                      where x.account_id = p.account_id and x.transaction_id = p.transaction_id
                        and x.entry_type = 'CREDIT') = 0
            ) found
            where reason is not null
            order by transaction_id, reason
            """)
        .param("start", last.periodEnd())
        .param("lookback", last.periodEnd().minusDays(LATE_LOOKBACK_DAYS))
        .param("end", end)
        .param("snapshot", last.snapshot())
        .update();
  }

  /** 모은 기록의 계정별 합. 이체 미결제는 이체 원장의 상대로 계산한다. 기록이 없는 계정도 0원으로 돌려준다. */
  Map<GlAccount, AccountTotals> sumByAccount() {
    Map<GlAccount, AccountTotals> totals = new EnumMap<>(GlAccount.class);
    for (GlAccount account : GlAccount.values()) {
      totals.put(account, AccountTotals.none(account));
    }
    jdbcClient
        .sql(
            """
            select account_code,
                   coalesce(sum(amount) filter (where entry_type = 'DEBIT'), 0) as debit,
                   coalesce(sum(amount) filter (where entry_type = 'CREDIT'), 0) as credit,
                   coalesce(sum(amount) filter (where entry_type = 'DEBIT' and late), 0) as late_debit,
                   coalesce(sum(amount) filter (where entry_type = 'CREDIT' and late), 0) as late_credit
            from (
                select account_code, entry_type, amount, late from closing_entries
                union all
                select 'TRANSFER_CLEARING',
                       case c.entry_type when 'DEBIT' then 'CREDIT' else 'DEBIT' end, p.amount, c.late
                from closing_entries c join pending_credits p using (transaction_id)
                where c.source = 'CUSTOMER'
            ) entries
            group by account_code
            """)
        .query(
            (row, index) ->
                new AccountTotals(
                    GlAccount.valueOf(row.getString("account_code")),
                    row.getBigDecimal("debit"),
                    row.getBigDecimal("credit"),
                    row.getBigDecimal("late_debit"),
                    row.getBigDecimal("late_credit")))
        .list()
        .forEach(total -> totals.put(total.account(), total));
    return totals;
  }

  long countLateEntries() {
    return jdbcClient
        .sql("select count(*) from closing_entries where late")
        .query(Long.class)
        .single();
  }

  Map<GlAccount, BigDecimal> findBalances(long closingId) {
    Map<GlAccount, BigDecimal> balances = new EnumMap<>(GlAccount.class);
    jdbcClient
        .sql(
            "select account_code, closing_balance from daily_closing_balances where closing_id = :id")
        .param("id", closingId)
        .query(
            row -> {
              balances.put(GlAccount.valueOf(row.getString(1)), row.getBigDecimal(2));
            });
    return balances;
  }

  /** 결과를 저장하고 번호를 돌려준다. 막혔던 날이면 같은 번호의 기록을 지금 상태로 바꾼다. */
  long save(ClosingResult result, OffsetDateTime start, OffsetDateTime end) {
    for (String table : List.of("daily_closing_mismatches", "daily_closing_balances")) {
      jdbcClient
          .sql(
              "delete from "
                  + table
                  + " where closing_id in (select closing_id from daily_closings"
                  + " where closing_type = 'DAILY' and status = 'BLOCKED' and closing_date = :date)")
          .param("date", result.date())
          .update();
    }
    return jdbcClient
        .sql(
            """
            insert into daily_closings (closing_type, closing_date, status, period_start, period_end, snapshot,
                blocked_reason, mismatch_count, late_entry_count, finished_at)
            values ('DAILY', :date, :status, :start, :end,
                case :status when 'CLOSED' then pg_current_snapshot() end,
                :reason, :mismatches, :late, clock_timestamp())
            on conflict (closing_date) where closing_type = 'DAILY' do update
            set status = excluded.status, period_start = excluded.period_start, period_end = excluded.period_end,
                snapshot = excluded.snapshot, blocked_reason = excluded.blocked_reason,
                mismatch_count = excluded.mismatch_count, late_entry_count = excluded.late_entry_count,
                finished_at = excluded.finished_at
            returning closing_id
            """)
        .param("date", result.date())
        .param("status", result.blocked() ? "BLOCKED" : "CLOSED")
        .param("start", start)
        .param("end", end)
        .param("reason", name(result.blockedReason()))
        .param("mismatches", result.mismatchCount())
        .param("late", result.lateEntryCount())
        .query(Long.class)
        .single();
  }

  void saveBalance(long closingId, BigDecimal openingBalance, AccountTotals totals) {
    jdbcClient
        .sql(
            """
            insert into daily_closing_balances (closing_id, account_code, opening_balance, debit_total,
                credit_total, closing_balance, late_debit_total, late_credit_total)
            values (:id, :account, :opening, :debit, :credit, :closing, :lateDebit, :lateCredit)
            """)
        .param("id", closingId)
        .param("account", totals.account().name())
        .param("opening", openingBalance)
        .param("debit", totals.debit())
        .param("credit", totals.credit())
        .param("closing", totals.closingBalance(openingBalance))
        .param("lateDebit", totals.lateDebit())
        .param("lateCredit", totals.lateCredit())
        .update();
  }

  void saveMismatches(long closingId) {
    jdbcClient
        .sql(
            """
            insert into daily_closing_mismatches
            select :id, transaction_id, reason from closing_mismatches order by transaction_id limit :limit
            """)
        .param("id", closingId)
        .param("limit", MAX_MISMATCHES)
        .update();
  }

  /** 늦은 기록은 모두 남긴다. 일부만 남기면 일계표의 합과 내역이 달라진다. */
  void saveLateEntries(long closingId) {
    jdbcClient
        .sql(
            """
            insert into daily_closing_late_entries
            select :id, source, entry_id, transaction_id, occurred_at from closing_entries where late
            """)
        .param("id", closingId)
        .update();
  }

  private static String name(ClosingBlockReason reason) {
    return reason == null ? null : reason.name();
  }
}
