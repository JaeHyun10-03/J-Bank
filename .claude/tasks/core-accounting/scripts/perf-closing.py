"""하루 10만 건의 일마감 시간과 계정 내역 조회(PERF-01·02).

  python3 perf-closing.py <완료 커밋의 jar>
perf-posting.py prepare가 만든 DB를 복사해, 원장 40만 줄이 쌓인 뒤 하루 10만 건(이체 6만, 입금 2만 5천, 출금 1만 5천)씩
8일을 넣는다. 앞선 7일을 마감한 다음 마지막 날을 3번 마감한다. 되풀이할 때는 그 마감만 지운다.
"""
import http.client, importlib, json, os, statistics, subprocess, sys, time

posting = importlib.import_module("perf-posting")
sql, DATABASE, TABLES = posting.sql, "jbank_perf_closing", ["ledger_entries", "gl_entries", "transactions", "pending_credits"]
JAR = sys.argv[1]
OPERATOR = {"JBANK_OPERATOR_LOGIN_ID": "perf-admin", "JBANK_OPERATOR_PASSWORD": "perf-admin-password-1234"}
os.environ.update(OPERATOR)


def fill():
    sql("postgres", f"drop database if exists {DATABASE}")
    sql("postgres", f"create database {DATABASE} template {posting.TEMPLATE}")
    with posting.Server(JAR, DATABASE):
        pass
    sql(DATABASE, """
        set session_replication_role = replica;
        truncate transactions, daily_closings restart identity cascade;
        create temp table people as
        select account_id, row_number() over (order by account_id) - 1 as no from accounts a join customers c using (customer_id) where login_id like 'perf%';
        create temp table rows as
        select n, at, kind, (select account_id from people where no = n % 20) as mine, (select account_id from people where no = (n + 1) % 20) as other
        from (
            -- 마감하기 전의 1년
            select n, today - interval '373 days' + n * interval '115 seconds' as at, case when n % 2 = 0 then 'TRANSFER' else 'DEPOSIT' end as kind
            from generate_series(1, 270000) n, (select date_trunc('day', now() at time zone 'Asia/Seoul') at time zone 'Asia/Seoul' as today) t
            union all
            select 270000 + n, today - interval '8 days' + (n - 0.5) * interval '0.864 seconds', case when n % 20 < 12 then 'TRANSFER' when n % 20 < 17 then 'DEPOSIT' else 'WITHDRAWAL' end
            from generate_series(1, 800000) n, (select date_trunc('day', now() at time zone 'Asia/Seoul') at time zone 'Asia/Seoul' as today) t) r;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, processed_at, created_at)
        select n, kind, case when kind <> 'DEPOSIT' then mine end, case when kind <> 'WITHDRAWAL' then other end, 1, 'P' || n, 'COMPLETED', at, at from rows order by n;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at, created_at)
        select account_id, n, type, 1, 0, at, at from (
            select mine as account_id, n, 'DEBIT' as type, at from rows where kind <> 'DEPOSIT'
            union all select other, n, 'CREDIT', case when kind = 'TRANSFER' then at + interval '0.1 seconds' else at end from rows where kind <> 'WITHDRAWAL') e order by at, n;
        insert into pending_credits (transaction_id, account_id, amount, created_at, applied_at)
        select n, other, 1, at, at + interval '0.1 seconds' from rows where kind = 'TRANSFER' order by n;
        insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
        select n, 'CASH', case kind when 'DEPOSIT' then 'DEBIT' else 'CREDIT' end, 1, at from rows where kind <> 'TRANSFER' and n > 270000 order by n;
        with opening as (
            insert into daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
            select 'OPENING', (now() at time zone 'Asia/Seoul')::date - 8, 'CLOSED', ((now() at time zone 'Asia/Seoul')::date - 8)::timestamp at time zone 'Asia/Seoul', pg_current_snapshot(), now()
            returning closing_id)
        insert into daily_closing_balances
        select closing_id, account, 0, 0, 0, case when account in ('CASH', 'DEMAND_DEPOSIT') then 135000 else 0 end from opening, unnest(array['CASH', 'DEMAND_DEPOSIT',
            'TRANSFER_CLEARING', 'TIME_DEPOSIT', 'INTEREST_EXPENSE', 'UNPAID_PRINCIPAL', 'RETAINED_EARNINGS', 'SUSPENSE']) account;""")
    sql(DATABASE, "vacuum analyze")


def day(back):
    return sql(DATABASE, f"select (now() at time zone 'Asia/Seoul')::date - {back}")


def scans():
    # 방금 끝난 연결의 통계가 모이기를 기다린다.
    time.sleep(2)
    rows = sql(DATABASE, f"select relname, seq_scan from pg_stat_user_tables where relname in ({', '.join(repr(t) for t in TABLES)})")
    return {name: int(count) for name, count in (row.split("|") for row in rows.splitlines())}


def close(run_date, attempt):
    environment = {**os.environ, "SPRING_DATASOURCE_URL": f"jdbc:postgresql://localhost:5432/{DATABASE}"}
    started = time.perf_counter()
    done = subprocess.run(["java", "-jar", JAR, "--spring.profiles.active=local,batch", "--spring.batch.job.name=dailyClosingJob", f"runDate={run_date}", f"attempt={attempt}"],
                          env=environment, capture_output=True, text=True)
    whole = time.perf_counter() - started
    if done.returncode:
        raise SystemExit(done.stdout[-3000:])
    step = float(sql(DATABASE, "select extract(epoch from end_time - start_time) from batch_step_execution order by step_execution_id desc limit 1"))
    return step, whole


def entries():
    """마지막 날 보통예금의 내역을 50줄씩 이어 30쪽."""
    connection = http.client.HTTPConnection("localhost", posting.PORT)
    connection.request("POST", "/api/v1/admin/auth/login", json.dumps({"loginId": "perf-admin", "password": "perf-admin-password-1234"}), {"Content-Type": "application/json"})
    response = connection.getresponse()
    assert response.status == 200, response.read()
    response.read()
    headers = {"Cookie": "; ".join(h.split(";")[0] for h in response.headers.get_all("Set-Cookie"))}
    closing = sql(DATABASE, "select closing_id from daily_closings order by period_end desc limit 1")
    times, seen, cursor = [], set(), ""
    for _ in range(30):
        started = time.perf_counter()
        connection.request("GET", f"/api/v1/admin/daily-closings/{closing}/accounts/DEMAND_DEPOSIT/entries?size=50{cursor}", headers=headers)
        response = connection.getresponse()
        body = json.loads(response.read())
        times.append((time.perf_counter() - started) * 1000)
        assert response.status == 200, body
        seen.update(row["entryId"] for row in body["data"]["content"])
        cursor = "&cursor=" + body["data"]["nextCursor"]
    return times, len(seen)


fill()
print("원장", sql(DATABASE, "select count(*) from ledger_entries"), "줄, 마지막 날",
      sql(DATABASE, "select count(*) from transactions where processed_at >= ((now() at time zone 'Asia/Seoul')::date - 1)::timestamp at time zone 'Asia/Seoul'"), "건")
step, _ = close(day(2), 0)
print(f"앞선 7일: 모두 {step:.1f}초", flush=True)
times, full = [], {}
for attempt in range(1, 4):
    before = scans()
    step, whole = close(day(1), attempt)
    used = {name: count - before[name] for name, count in scans().items()}
    full = {name: full.get(name, 0) + count for name, count in used.items()}
    times.append(step)
    print(f"{attempt}회: 마감 {step:.2f}초(프로세스 전체 {whole:.1f}초), 표 전체 훑기 {used}", flush=True)
    if attempt < 3:
        sql(DATABASE, "delete from daily_closing_balances where closing_id = (select max(closing_id) from daily_closings); delete from daily_closings where closing_id = (select max(closing_id) from daily_closings)")
print(sql(DATABASE, "select string_agg(account_code || ' ' || debit_total || '/' || credit_total || '/' || closing_balance, ', ' order by account_code) from daily_closing_balances where closing_id = (select max(closing_id) from daily_closings) and (debit_total > 0 or closing_balance > 0)"))
with posting.Server(JAR, DATABASE):
    before = scans()
    pages, rows = entries()
    used = {name: count - before[name] for name, count in scans().items()}
print(f"계정 내역 30쪽: 중앙값 {statistics.median(pages):.1f}ms, p95 {posting.p(pages, 95):.1f}ms, 최대 {max(pages):.1f}ms, 서로 다른 줄 {rows}, 표 전체 훑기 {used}")
bad = max(times) > 10 or full["ledger_entries"] > 0 or used["ledger_entries"] > 0
print("기준 미달" if bad else "기준 충족")
sys.exit(bad)
