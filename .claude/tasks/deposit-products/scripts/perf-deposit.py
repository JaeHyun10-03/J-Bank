"""만기 배치, 상품 가입, 일마감의 작업 전후 비교.

  python3 perf-deposit.py maturity|subscribe|closing <직전 jar> <직후 jar>

core-accounting의 perf-posting.py prepare가 만든 DB(jbank_perf)를 복사해, 직전과 직후 빌드의 DB를 같은 내용으로 만든다.
먼저 직전 빌드끼리 3쌍을 재서 같은 빌드의 차이를 본 다음 직전과 직후를 번갈아 3회씩 잰다.
compose의 postgres·redis가 떠 있어야 하고, 다른 일을 함께 돌리지 않는다.
"""
import importlib, os, pathlib, statistics, subprocess, sys, time

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2] / "core-accounting/scripts"))
posting = importlib.import_module("perf-posting")
sql, p = posting.sql, posting.p
KIND, JARS = sys.argv[1], {"직전": sys.argv[2], "직후": sys.argv[3]}
BASE = {"직전": f"jbank_perf_dep_{KIND}_before", "직후": f"jbank_perf_dep_{KIND}_after"}
CONTRACTS = 10_000
problems = []


def clone(source, target):
    sql("postgres", f"drop database if exists {target}")
    sql("postgres", f"create database {target} template {source}")


def batch(name, database, job, run_date, attempt=0):
    """배치 하나를 끝까지 돌리고 스텝에 걸린 초를 돌려준다."""
    environment = {**os.environ, "SPRING_DATASOURCE_URL": f"jdbc:postgresql://localhost:5432/{database}"}
    done = subprocess.run(["java", "-jar", JARS[name], "--spring.profiles.active=local,batch", f"--spring.batch.job.name={job}",
                           f"runDate={run_date}", f"attempt={attempt}"], env=environment, capture_output=True, text=True)
    if done.returncode:
        raise SystemExit(done.stdout[-3000:])
    return float(sql(database, "select extract(epoch from end_time - start_time) from batch_step_execution order by step_execution_id desc limit 1"))


def expect(what, actual, wanted):
    if str(actual) != str(wanted):
        problems.append(f"{what}: {actual} (기대 {wanted})")


def check_books(database):
    expect(f"{database} 잔액이 원장과 다른 계좌", sql(database, """select count(*) from accounts a left join (select account_id,
        sum(case entry_type when 'CREDIT' then amount else -amount end) as total from ledger_entries group by 1) s using (account_id)
        where a.current_balance_cache <> coalesce(s.total, 0)"""), 0)
    expect(f"{database} 차변 - 대변", sql(database, """select coalesce(sum(case entry_type when 'DEBIT' then amount else -amount end), 0)::float
        from accounting_entries where occurred_at >= (select period_end from daily_closings where closing_type = 'OPENING')"""), 0)


def rounds(measure):
    """같은 빌드 3쌍, 이어서 직전·직후 3쌍. 먼저 재는 쪽을 번갈아 바꾼다."""
    result = []
    for sides in (["직전", "직전"], ["직전", "직후"]):
        rows = ([], [])
        for turn in range(3):
            for i in ((0, 1) if turn % 2 == 0 else (1, 0)):
                value = measure(sides[i])
                rows[i].append(value)
                label = sides[i] if sides[0] != sides[1] else "같은 빌드 " + "가나"[i]
                print(f"{turn + 1}회 {label}: " + ", ".join(f"{k} {v:.2f}" for k, v in value.items()), flush=True)
        result.append([{k: statistics.median(r[k] for r in side) for k in side[0]} for side in rows])
    return result


def judge(result, limits, percent):
    """한쪽만 재는 값(직후의 중도해지)은 limits에 없고 기록만 한다."""
    (left, right), (before, after) = result
    bad = False
    for key, limit in limits.items():
        unit = "%" if percent else "ms"
        change = lambda a, b: (b / a - 1) * 100 if percent else b - a
        noise, diff = change(left[key], right[key]), change(before[key], after[key])
        bad |= diff > limit or abs(noise) > limit
        print(f"{key}: {before[key]:.2f} → {after[key]:.2f} ({diff:+.2f}{unit}, 기준 +{limit}{unit} 이하, 같은 빌드끼리 {noise:+.2f}{unit})")
    return bad


def maturity():
    # 직전 빌드의 DB에 자료를 넣고 그것을 복사해 올린다. 그래야 직후의 계약도 마이그레이션이 조건을 채운 것이 된다.
    clone(posting.TEMPLATE, BASE["직전"])
    with posting.Server(JARS["직전"], BASE["직전"]):
        pass
    sql(BASE["직전"], f"""
        begin;
        create temp table owner as select customer_id from customers where login_id = 'perf1';
        create temp table opened as select n, nextval('accounts_account_id_seq') as account_id, nextval('product_contracts_contract_id_seq') as contract_id,
            nextval('transactions_transaction_id_seq') as deposit, nextval('transactions_transaction_id_seq') as subscription from generate_series(1, {CONTRACTS}) n;
        insert into accounts select (jsonb_populate_record(a, jsonb_build_object('account_id', o.account_id, 'account_number', 'PERF-' || o.n, 'current_balance_cache', 0))).*
        from opened o, accounts a where a.account_id = (select min(account_id) from accounts join owner using (customer_id));
        insert into product_contracts (contract_id, customer_id, product_code, account_id, subscription_amount, subscribed_at, maturity_at, status)
        select contract_id, customer_id, 'j-farm', account_id, 1000000, now() - interval '1 year', now(), 'ACTIVE' from opened, owner;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, processed_at)
        select deposit, 'DEPOSIT', null::bigint, account_id, 1000000, 'PERF-DEPOSIT-' || n, 'COMPLETED', now() from opened
        union all select subscription, 'SUBSCRIPTION', account_id, null, 1000000, 'SUBSCRIBE-' || contract_id, 'COMPLETED', now() from opened;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at)
        select account_id, deposit, 'CREDIT', 1000000, 1000000, now() from opened union all select account_id, subscription, 'DEBIT', 1000000, 0, now() from opened;
        insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
        select deposit, 'CASH', 'DEBIT', 1000000, now() from opened union all select subscription, 'TIME_DEPOSIT', 'CREDIT', 1000000, now() from opened;
        commit;""")
    clone(BASE["직전"], BASE["직후"])
    with posting.Server(JARS["직후"], BASE["직후"]):
        pass
    for database in BASE.values():
        posting.settle(database)
    today = sql(BASE["직전"], "select (now() at time zone 'Asia/Seoul')::date")
    net = {"직전": 1030000, "직후": 1025380}

    def measure(name):
        database = "jbank_perf_dep_run"
        clone(BASE[name], database)
        seconds = batch(name, database, "interestMaturityJob", today)
        expect(f"{name} 지급한 계약", sql(database, f"""select count(*) from product_contracts c join accounts a using (account_id)
            where c.status = 'MATURED' and a.account_number like 'PERF-%' and a.current_balance_cache = {net[name]}"""), CONTRACTS)
        check_books(database)
        return {"초": seconds}

    bad = judge(rounds(measure), {"초": 30}, percent=True)
    sql("postgres", "drop database jbank_perf_dep_run")
    return bad


def subscribe():
    for name, database in BASE.items():
        clone(posting.TEMPLATE, database)
        with posting.Server(JARS[name], database):
            mine = posting.accounts(database)[0]
            status, data, _ = posting.Client("perf1").call("POST", f"/api/v1/accounts/{mine[0]}/deposit", {"amount": "900000000.00", "channel": "MOBILE"})
            assert status in (200, 201), data

    def measure(name):
        database = BASE[name]
        posting.settle(database)
        mine, times, closing = posting.accounts(database)[0], [], []
        body = {"accountNumber": mine[1], "subscriptionAmount": "10000.00"}
        with posting.Server(JARS[name], database):
            client = posting.Client("perf1")
            for i in range(1_100):
                status, data, elapsed = client.call("POST", "/api/v1/products/j-farm/subscriptions", body)
                expect(f"{name} 가입 응답", status, 201)
                if i >= 100:
                    times.append(elapsed)
            if name == "직후":
                for contract in sql(database, "select contract_id from product_contracts where status = 'ACTIVE' order by 1 desc limit 300").split():
                    status, data, elapsed = client.call("POST", f"/api/v1/contracts/{contract}/termination", {"expectedTotalAmount": "10000"})
                    expect("중도해지 응답", status, 200)
                    closing.append(elapsed)
        summary = {"중앙값": statistics.median(times), "p95": p(times, 95)}
        if closing:
            # 새 기능이라 비교하지 않고 기록만 한다. 앞의 100번은 준비 실행이다.
            summary |= {"중도해지 중앙값": statistics.median(closing[100:]), "중도해지 p95": p(closing[100:], 95)}
        return summary

    bad = judge(rounds(measure), {"중앙값": 2, "p95": 5}, percent=False)
    for database in BASE.values():
        check_books(database)
    return bad


DAY = "date_trunc('day', now() at time zone 'Asia/Seoul') at time zone 'Asia/Seoul'"


def fill_days(name):
    """원장 40만 줄이 쌓인 뒤 하루 10만 건(이체 6만, 입금 2만, 이자 1만, 출금 1만)씩 8일. 직후에만 이자의 세금이 있다."""
    database, taxed = BASE[name], name == "직후"
    clone(posting.TEMPLATE, database)
    with posting.Server(JARS[name], database):
        pass
    sql(database, f"""
        set session_replication_role = replica;
        truncate transactions, daily_closings restart identity cascade;
        create temp table people as
        select account_id, customer_id, row_number() over (order by account_id) - 1 as no from accounts a join customers c using (customer_id) where login_id like 'perf%';
        create temp table rows as
        select n, at, kind, a.account_id as mine, b.account_id as other, b.customer_id as owner
        from (
            select n, {DAY} - interval '373 days' + n * interval '115 seconds' as at, case when n % 2 = 0 then 'TRANSFER' else 'DEPOSIT' end as kind
            from generate_series(1, 270000) n
            union all
            select 270000 + n, {DAY} - interval '8 days' + (n - 0.5) * interval '0.864 seconds',
                case when n % 20 < 12 then 'TRANSFER' when n % 20 < 16 then 'DEPOSIT' when n % 20 < 18 then 'INTEREST' else 'WITHDRAWAL' end
            from generate_series(1, 800000) n) r
        join people a on a.no = n % 20 join people b on b.no = (n + 1) % 20;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, processed_at, created_at)
        select n, kind, case when kind in ('TRANSFER', 'WITHDRAWAL') then mine end, case when kind <> 'WITHDRAWAL' then other end, 100, 'P' || n, 'COMPLETED', at, at from rows order by n;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at, created_at)
        select account_id, n, type, 100, 0, at, at from (
            select mine as account_id, n, 'DEBIT' as type, at from rows where kind in ('TRANSFER', 'WITHDRAWAL')
            union all select other, n, 'CREDIT', case when kind = 'TRANSFER' then at + interval '0.1 seconds' else at end from rows where kind <> 'WITHDRAWAL') e order by at, n;
        insert into pending_credits (transaction_id, account_id, amount, created_at, applied_at)
        select n, other, 100, at, at + interval '0.1 seconds' from rows where kind = 'TRANSFER' order by n;
        insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
        select n, case kind when 'INTEREST' then 'INTEREST_EXPENSE' else 'CASH' end, case kind when 'WITHDRAWAL' then 'CREDIT' else 'DEBIT' end,
            case when kind = 'INTEREST' and {taxed} then 110 else 100 end, at from rows where kind <> 'TRANSFER' and n > 270000 order by n;
        insert into product_contracts (contract_id, customer_id, product_code, account_id, subscription_amount, subscribed_at, maturity_at, status)
        select n, owner, 'j-farm', other, 1000, at - interval '1 year', at, 'MATURED' from rows where kind = 'INTEREST';
        with opening as (
            insert into daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
            select 'OPENING', ({DAY} at time zone 'Asia/Seoul')::date - 8, 'CLOSED', {DAY} - interval '8 days', pg_current_snapshot(), now()
            returning closing_id)
        insert into daily_closing_balances
        select closing_id, account, 0, 0, 0, case when account in ('CASH', 'DEMAND_DEPOSIT') then 13500000 else 0 end from opening, unnest(array['CASH', 'DEMAND_DEPOSIT',
            'TRANSFER_CLEARING', 'TIME_DEPOSIT', 'INTEREST_EXPENSE', 'UNPAID_PRINCIPAL', 'RETAINED_EARNINGS', 'SUSPENSE']) account;""")
    if taxed:
        # 지급 기록의 원금 거래는 마감이 보지 않아 있는 번호와 겹치지 않는 값만 넣는다.
        sql(database, """
            set session_replication_role = replica;
            insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
            select transaction_id, 'WITHHOLDING_TAX', 'CREDIT', 10, processed_at from transactions where transaction_type = 'INTEREST' order by 1;
            insert into contract_payouts (contract_id, payout_type, principal, applied_rate, held_days, gross_interest, income_tax, local_income_tax,
                account_id, paid_at, principal_transaction_id, interest_transaction_id)
            select transaction_id, 'MATURITY', 1000, 0.03, 365, 110, 10, 0, to_account_id, processed_at, -transaction_id, transaction_id
            from transactions where transaction_type = 'INTEREST' order by 1;""")
    sql(database, "vacuum analyze")


def closing():
    days = lambda back: sql(BASE["직전"], f"select (now() at time zone 'Asia/Seoul')::date - {back}")
    for name, database in BASE.items():
        fill_days(name)
        print(f"{name}: 원장 {sql(database, 'select count(*) from ledger_entries')}줄, 이자 "
              + sql(database, "select count(*) from transactions where transaction_type = 'INTEREST'")
              + f"건, 앞선 7일 마감 {batch(name, database, 'dailyClosingJob', days(2)):.1f}초", flush=True)
    attempt, scanned = 0, 0

    def scans(database):
        # 방금 끝난 연결의 통계가 모이기를 기다린다.
        time.sleep(2)
        return int(sql(database, "select seq_scan from pg_stat_user_tables where relname = 'ledger_entries'"))

    def measure(name):
        nonlocal attempt, scanned
        database, attempt = BASE[name], attempt + 1
        sql(database, f"""create temp table again as select closing_id from daily_closings where closing_type = 'DAILY' and closing_date = '{days(1)}';
            delete from daily_closing_balances where closing_id in (select closing_id from again);
            delete from daily_closings where closing_id in (select closing_id from again)""")
        before = scans(database)
        seconds = batch(name, database, "dailyClosingJob", days(1), attempt)
        scanned += scans(database) - before
        expect(f"{name} 마감", sql(database, f"select status from daily_closings where closing_date = '{days(1)}' and closing_type = 'DAILY'"), "CLOSED")
        if name == "직후":
            slowest.append(seconds)
        return {"초": seconds}

    slowest = []
    bad = judge(rounds(measure), {"초": 20}, percent=True)
    print(f"직후의 가장 느린 마감 {max(slowest):.2f}초(기준 10초 이하), 원장 표 전체 훑기 {scanned}회")
    print(sql(BASE["직후"], """select string_agg(account_code || ' ' || debit_total::float || '/' || credit_total::float || '/' || closing_balance::float, ', ' order by account_code)
        from daily_closing_balances where closing_id = (select max(closing_id) from daily_closings) and (debit_total > 0 or credit_total > 0)"""))
    return bad or max(slowest) > 10 or scanned > 0


bad = {"maturity": maturity, "subscribe": subscribe, "closing": closing}[KIND]()
for problem in sorted(set(problems))[:10]:
    print("문제:", problem)
print("기준 미달" if bad or problems else "기준 충족")
sys.exit(bool(bad or problems))
