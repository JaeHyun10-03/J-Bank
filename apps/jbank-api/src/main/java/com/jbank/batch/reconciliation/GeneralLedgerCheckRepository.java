package com.jbank.batch.reconciliation;

import com.jbank.support.reconciliation.domain.GeneralLedgerCheck;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 은행 쪽 기록과 마감의 검사에 쓸 합계. 마감이 본 시점을 다루므로 JPA가 아닌 SQL로 쓴다. */
@Repository
public class GeneralLedgerCheckRepository {

  private final JdbcClient jdbcClient;

  GeneralLedgerCheckRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /**
   * 원장 전체를 읽으므로 지금의 트랜잭션 번호는 일마감처럼 한 번만 구한다. 행마다 구하면 그 계산이 읽는 시간보다 길어진다.
   *
   * @param lateLookbackDays 늦은 기록을 찾는 범위. 일마감과 같아야 다음 마감에 들어갈 기록만 뺀다.
   */
  public GeneralLedgerCheck check(int lateLookbackDays) {
    return jdbcClient
        .sql(
            """
            with opening as materialized (
                select closing_id, period_end, snapshot from daily_closings where closing_type = 'OPENING'
            ), last_closed as materialized (
                select c.period_end, c.snapshot, b.closing_balance as deposit
                from daily_closings c
                join daily_closing_balances b on b.closing_id = c.closing_id and b.account_code = 'DEMAND_DEPOSIT'
                where c.status = 'CLOSED' order by c.period_end desc limit 1
            ), posted as (
                select coalesce(sum(e.amount) filter (where e.entry_type = 'DEBIT'), 0) as debit,
                       coalesce(sum(e.amount) filter (where e.entry_type = 'CREDIT'), 0) as credit
                from opening o cross join current_transaction now
                join accounting_entries e
                    on e.occurred_at >= o.period_end or not entry_visible_in(e.inserted_by, o.snapshot, now.xid)
            ), closed_ledger as (
                select coalesce(sum(case le.entry_type when 'CREDIT' then le.amount else -le.amount end)
                           filter (where not late), 0) as total,
                       count(*) filter (where late) as late_count
                from last_closed c cross join current_transaction now
                join ledger_entries le on le.occurred_at < c.period_end
                cross join lateral (
                    select le.occurred_at >= c.period_end - make_interval(days => :lateLookbackDays)
                       and not entry_visible_in(le.xmin, c.snapshot, now.xid) as late) l
            )
            select posted.debit as debit_total, posted.credit as credit_total,
                   (select b.closing_balance from opening join daily_closing_balances b using (closing_id)
                     where b.account_code = 'TIME_DEPOSIT')
                     + (select coalesce(sum(case entry_type when 'CREDIT' then amount else -amount end), 0)
                          from gl_entries where account_code = 'TIME_DEPOSIT') as time_deposit_balance,
                   (select coalesce(sum(subscription_amount), 0) from product_contracts
                     where status = 'ACTIVE') as active_contract_total,
                   last_closed.deposit as closed_deposit_balance,
                   closed_ledger.total as closed_ledger_total,
                   closed_ledger.late_count as pending_late_entry_count
            from posted, last_closed, closed_ledger
            """)
        .param("lateLookbackDays", lateLookbackDays)
        .query(GeneralLedgerCheck.class)
        .single();
  }
}
