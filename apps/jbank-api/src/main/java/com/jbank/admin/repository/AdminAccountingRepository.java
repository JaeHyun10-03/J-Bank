package com.jbank.admin.repository;

import com.jbank.admin.dto.AdminAccountingEntry;
import com.jbank.admin.dto.AdminDailyClosing;
import com.jbank.admin.dto.AdminDailyClosingDetail.Balance;
import com.jbank.admin.dto.AdminDailyClosingDetail.ClosingMismatch;
import com.jbank.admin.dto.AdminDailyClosingDetail.LateEntry;
import com.jbank.global.paging.Cursor;
import com.jbank.ledger.domain.ClosingMismatchReason;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.GlAccount;
import com.jbank.transfer.domain.TransactionType;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 마감 결과와 마감에 들어간 기록의 조회. 마감이 본 시점(스냅샷)으로 걸러야 해서 SQL로 쓴다. */
@Repository
public class AdminAccountingRepository {

  /** 화면에 주는 늦은 기록의 최대 수. 전체 건수는 마감에 있다. */
  private static final int MAX_LATE_ENTRIES = 100;

  private static final String SELECT_CLOSING =
      """
      select closing_id::text as closing_id, closing_type as type, closing_date as date, status, period_start,
             period_end, blocked_reason, mismatch_count, late_entry_count, finished_at
      from daily_closings
      """;

  /**
   * @param lastClosedDate 마지막으로 마감한 날. 기초잔액뿐이면 그 전날이다. 기초잔액의 날도 마감해야 하기 때문이다.
   */
  public record Progress(boolean blocked, LocalDate lastClosedDate) {}

  private final JdbcClient jdbcClient;

  public AdminAccountingRepository(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  /** 최신순. 마감은 날짜 순서대로만 만들어지고 막힌 날은 같은 번호를 이어 쓰므로 번호가 날짜의 순서다. */
  public List<AdminDailyClosing> findClosings(long beforeId, int limit) {
    return jdbcClient
        .sql(SELECT_CLOSING + " where closing_id < :beforeId order by closing_id desc limit :limit")
        .param("beforeId", beforeId)
        .param("limit", limit)
        .query(AdminDailyClosing.class)
        .list();
  }

  public Optional<AdminDailyClosing> findClosing(long closingId) {
    return jdbcClient
        .sql(SELECT_CLOSING + " where closing_id = :id")
        .param("id", closingId)
        .query(AdminDailyClosing.class)
        .optional();
  }

  public Progress findProgress() {
    return jdbcClient
        .sql(
            """
            select exists (select 1 from daily_closings where status = 'BLOCKED') as blocked,
                   (select case closing_type when 'OPENING' then closing_date - 1 else closing_date end
                      from daily_closings where status = 'CLOSED' order by closing_id desc limit 1)
                     as last_closed_date
            """)
        .query(Progress.class)
        .single();
  }

  public List<Balance> findBalances(long closingId) {
    return jdbcClient
        .sql("select * from daily_closing_balances where closing_id = :id")
        .param("id", closingId)
        .query(
            (row, index) -> {
              GlAccount account = GlAccount.valueOf(row.getString("account_code"));
              return new Balance(
                  account,
                  account.increasesOn(),
                  row.getBigDecimal("opening_balance"),
                  row.getBigDecimal("debit_total"),
                  row.getBigDecimal("credit_total"),
                  row.getBigDecimal("closing_balance"),
                  row.getBigDecimal("late_debit_total"),
                  row.getBigDecimal("late_credit_total"));
            })
        .list()
        .stream()
        // 일계표의 줄 순서는 계정을 적은 순서다.
        .sorted(Comparator.comparing(Balance::account))
        .toList();
  }

  public List<ClosingMismatch> findMismatches(long closingId) {
    return jdbcClient
        .sql(
            """
            select m.transaction_id, t.transaction_type, t.amount, m.reason
            from daily_closing_mismatches m join transactions t using (transaction_id)
            where m.closing_id = :id order by m.transaction_id
            """)
        .param("id", closingId)
        .query(
            (row, index) ->
                new ClosingMismatch(
                    row.getString("transaction_id"),
                    TransactionType.valueOf(row.getString("transaction_type")),
                    row.getBigDecimal("amount"),
                    ClosingMismatchReason.valueOf(row.getString("reason"))))
        .list();
  }

  public List<LateEntry> findLateEntries(long closingId) {
    return jdbcClient
        .sql(
            """
            select coalesce(gl.account_code, 'DEMAND_DEPOSIT') as account_code, l.transaction_id,
                   coalesce(gl.entry_type, le.entry_type) as entry_type,
                   coalesce(gl.amount, le.amount) as amount, l.occurred_at
            from (select * from daily_closing_late_entries where closing_id = :id
                  order by occurred_at desc, source, entry_id desc limit :limit) l
            left join ledger_entries le on l.source = 'CUSTOMER' and le.entry_id = l.entry_id
            left join gl_entries gl on l.source = 'BANK' and gl.gl_entry_id = l.entry_id
            order by l.occurred_at desc, l.source, l.entry_id desc
            """)
        .param("id", closingId)
        .param("limit", MAX_LATE_ENTRIES)
        .query(
            (row, index) ->
                new LateEntry(
                    GlAccount.valueOf(row.getString("account_code")),
                    row.getString("transaction_id"),
                    EntryType.valueOf(row.getString("entry_type")),
                    row.getBigDecimal("amount"),
                    row.getObject("occurred_at", OffsetDateTime.class)))
        .list();
  }

  /**
   * 마감에 들어간 한 계정의 내역. 최신순이다. 구간 안의 시각이라도 마감이 보지 못한 기록은 다음 마감의 것이라 뺀다.
   *
   * @param closing 확정된 하루의 마감.
   * @param before 이 위치보다 뒤의 것만 준다. 처음이면 null이다.
   */
  public List<AdminAccountingEntry> findEntries(
      AdminDailyClosing closing, GlAccount account, Cursor before, int limit) {
    Cursor from = before == null ? new Cursor(closing.periodEnd(), Long.MAX_VALUE) : before;
    return jdbcClient
        .sql(
            """
            select e.entry_id, e.occurred_at, e.transaction_id, t.transaction_type, e.entry_type, e.amount, e.late
            from (
                select entry_id, occurred_at, transaction_id, entry_type, amount, false as late
                from (%1$s) entries
                where occurred_at >= :start and occurred_at < :end
                  -- 아래의 행 비교만으로는 시각 인덱스의 범위가 좁아지지 않는다.
                  and occurred_at <= :beforeAt and (occurred_at, entry_id) < (:beforeAt, :beforeId)
                  and entry_visible_in(inserted_by, (select snapshot from daily_closings where closing_id = :id))
                union all
                select e.entry_id, e.occurred_at, e.transaction_id, e.entry_type, e.amount, true
                from daily_closing_late_entries l
                -- limit이 없으면 원장 전체를 읽어 해시로 묶는 계획이 나올 수 있다. 기록마다 기본 키로 찾게 한다.
                cross join lateral (
                    select * from (%1$s) x
                    where x.source = l.source and x.entry_id = l.entry_id
                    limit 1) e
                where l.closing_id = :id
                  and (e.occurred_at, e.entry_id) < (:beforeAt, :beforeId)
                order by occurred_at desc, entry_id desc limit :limit
            ) e
            join transactions t using (transaction_id)
            order by e.occurred_at desc, e.entry_id desc
            """
                .formatted(entriesOf(account)))
        .param("id", Long.parseLong(closing.closingId()))
        .param("account", account.name())
        .param("start", closing.periodStart())
        .param("end", closing.periodEnd())
        .param("beforeAt", from.at())
        .param("beforeId", from.id())
        .param("limit", limit)
        .query(
            (row, index) ->
                new AdminAccountingEntry(
                    row.getString("entry_id"),
                    row.getObject("occurred_at", OffsetDateTime.class),
                    row.getString("transaction_id"),
                    TransactionType.valueOf(row.getString("transaction_type")),
                    EntryType.valueOf(row.getString("entry_type")),
                    row.getBigDecimal("amount"),
                    row.getBoolean("late")))
        .list();
  }

  /**
   * 한 계정의 기록. 모든 계정을 묶은 accounting_entries 뷰로 조회하면 현금을 볼 때도 이체 쪽 계획이 함께 돌아 입금 대기 전체를 읽는다. 그래서 그 계정의
   * 표만 읽는다. 계정의 정의는 뷰와 같아야 한다.
   */
  private static String entriesOf(GlAccount account) {
    return switch (account) {
      case DEMAND_DEPOSIT ->
          """
          select 'CUSTOMER' as source, entry_id, transaction_id, entry_type, amount, occurred_at,
                 xmin as inserted_by
          from ledger_entries""";
        // limit이 없으면 입금 대기 전체를 읽어 묶는 계획이 나올 수 있다. 이체마다 키로 찾게 한다.
      case TRANSFER_CLEARING ->
          """
          select 'CUSTOMER' as source, le.entry_id, le.transaction_id,
                 case le.entry_type when 'DEBIT' then 'CREDIT' else 'DEBIT' end as entry_type,
                 pc.amount, le.occurred_at, le.xmin as inserted_by
          from ledger_entries le
          cross join lateral (
              select amount from pending_credits p where p.transaction_id = le.transaction_id limit 1) pc""";
      default ->
          """
          select 'BANK' as source, gl_entry_id as entry_id, transaction_id, entry_type, amount, occurred_at,
                 xmin as inserted_by
          from gl_entries where account_code = :account""";
    };
  }
}
