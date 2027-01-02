"""은행 쪽 분개와 시각 인덱스가 입금·출금·이체에 더하는 시간(PERF-01·02·06·07).

작업 시작 커밋과 완료 커밋의 빌드를, 내용이 같은 두 DB에 하나씩 붙여 번갈아 띄운다.
  python3 perf-posting.py prepare <직전 jar>        원장 80만 줄과 고객 20명을 만들고 DB를 둘로 복사한다
  python3 perf-posting.py one <직전 jar> <직후 jar>  한 명이 거래마다 1,000번씩 3회
  python3 perf-posting.py many <직전 jar> <직후 jar> 20명이 60초씩 3회. 같은 빌드끼리의 차이를 먼저 잰다
  python3 perf-posting.py turns <직전 jar> <직후 jar> many와 같되 서버를 하나씩 번갈아 띄운다

many는 두 서버를 함께 띄우고 20명이 10초마다 서버를 바꿔 보낸다. 한 서버씩 몇 분 간격으로 재면 같은 빌드도 그사이
기계 속도가 변해 23%까지 달랐다(logs/perf.md). 바꾼 직후 1초는 앞 서버의 뒤처리가 겹쳐 세지 않는다.
compose의 postgres·redis가 떠 있어야 한다.
"""
import http.client, json, math, multiprocessing, os, statistics, subprocess, sys, time, uuid

PORT, PEOPLE, TEMPLATE = 18081, 20, "jbank_perf"
DATABASES = {"직전": "jbank_perf_before", "직후": "jbank_perf_after"}
KINDS = ["입금", "출금", "이체"]
PSQL = ["docker", "exec", "-i", "compose-postgres-1", "psql", "-qU", "jbank", "-v", "ON_ERROR_STOP=1", "-tA", "-d"]


def sql(database, text):
    return subprocess.run([*PSQL, database], input=text, capture_output=True, text=True, check=True).stdout.strip()


class Client:
    def __init__(self, login, port=PORT):
        self.connection, self.cookies = http.client.HTTPConnection("localhost", port), {}
        status, data, _ = self.call("POST", "/api/v1/auth/login", {"loginId": login, "password": "seed-password-1234"})
        assert status == 200, data

    def call(self, method, path, body=None):
        headers = {"Content-Type": "application/json", "Cookie": "; ".join(f"{k}={v}" for k, v in self.cookies.items())}
        if "XSRF-TOKEN" in self.cookies:
            headers["X-CSRF-TOKEN"] = self.cookies["XSRF-TOKEN"]
        if method == "POST":
            headers["Idempotency-Key"] = str(uuid.uuid4())
        payload = json.dumps(body) if body else None
        started = time.perf_counter()
        self.connection.request(method, path, payload, headers)
        response = self.connection.getresponse()
        data = response.read()
        elapsed = (time.perf_counter() - started) * 1000
        for header in response.headers.get_all("Set-Cookie") or []:
            name, value = header.split(";")[0].split("=", 1)
            self.cookies[name] = value
        return response.status, data, elapsed

    def send(self, kind, mine, other):
        if kind == "이체":
            return self.call("POST", "/api/v1/transfers", {"fromAccountNumber": mine[1], "toAccountNumber": other[1], "amount": "1.00"})
        path = "deposit" if kind == "입금" else "withdraw"
        return self.call("POST", f"/api/v1/accounts/{mine[0]}/{path}", {"amount": "1.00", "channel": "MOBILE"})


class Server:
    def __init__(self, jar, database, *profiles, port=PORT):
        self.log, self.port = open(f"{jar}.log", "a"), port
        environment = {**os.environ, "SPRING_DATASOURCE_URL": f"jdbc:postgresql://localhost:5432/{database}",
                       "SPRING_PROFILES_ACTIVE": ",".join(["local", *profiles])}
        self.command, self.environment = ["java", "-jar", jar, f"--server.port={port}"], environment

    def __enter__(self):
        self.process = subprocess.Popen(self.command, stdout=self.log, stderr=self.log, env=self.environment)
        for _ in range(120):
            try:
                connection = http.client.HTTPConnection("localhost", self.port)
                connection.request("GET", "/readyz")
                if connection.getresponse().status == 200:
                    time.sleep(3)
                    return self
            except OSError:
                pass
            time.sleep(1)
        raise RuntimeError("서버가 뜨지 않음")

    def __exit__(self, *_):
        self.process.terminate()
        self.process.wait()


def accounts(database):
    rows = sql(database, "select a.account_id, a.account_number from accounts a join customers c using (customer_id) where login_id like 'perf%' order by 1")
    return [row.split("|") for row in rows.splitlines()]


def prepare(jar):
    sql("postgres", f"create database {TEMPLATE}")
    with Server(jar, TEMPLATE, "seed"):
        sql(TEMPLATE, f"""
            insert into customers (name, login_id, password_hash, resident_reg_no_encrypted, resident_reg_no_hash, birth_date,
                phone_encrypted, identity_verification_method, identity_verified_at, kyc_grade, aml_risk_level)
            select name, 'perf' || n, password_hash, resident_reg_no_encrypted, 'perf' || n, birth_date, phone_encrypted,
                identity_verification_method, identity_verified_at, kyc_grade, aml_risk_level
            from customers, generate_series(1, {PEOPLE}) n where login_id = 'kim01'""")
        for number in range(1, PEOPLE + 1):
            status, data, _ = Client(f"perf{number}").call("POST", "/api/v1/accounts", {"productType": "CHECKING", "initialDeposit": "0"})
            assert status in (200, 201), data
    # 1년 동안 입금과 이체가 쌓인 장부. 잔액은 원장의 합으로 맞춘다.
    sql(TEMPLATE, f"""
        set session_replication_role = replica;
        create temp table people as
        select account_id, row_number() over (order by account_id) - 1 as no from accounts a join customers c using (customer_id) where login_id like 'perf%';
        create temp table rows as
        select n, n % 3 <> 0 as transfer, now() - interval '365 days' + n * interval '64 seconds' as at,
            (select account_id from people where no = n % {PEOPLE}) as mine, (select account_id from people where no = (n + 1) % {PEOPLE}) as other
        from generate_series(1, 480000) n;
        insert into transactions (transaction_id, transaction_type, from_account_id, to_account_id, amount, idempotency_key, status, processed_at, created_at)
        select n, case when transfer then 'TRANSFER' else 'DEPOSIT' end, case when transfer then mine end, other, case when transfer then 1 else 100 end, 'P' || n, 'COMPLETED', at, at from rows order by n;
        insert into ledger_entries (account_id, transaction_id, entry_type, amount, balance_after_snapshot, occurred_at, created_at)
        select account_id, n, type, amount, 0, at, at from (
            select other as account_id, n, 'CREDIT' as type, case when transfer then 1 else 100 end as amount, at from rows
            union all select mine, n, 'DEBIT', 1, at from rows where transfer) e order by n, type desc;
        insert into pending_credits (transaction_id, account_id, amount, created_at, applied_at)
        select n, other, 1, at, at from rows where transfer order by n;
        select setval('transactions_transaction_id_seq', 480000);
        update accounts a set current_balance_cache = s.total from (
            select account_id, sum(case entry_type when 'CREDIT' then amount else -amount end) as total from ledger_entries group by 1) s
        where s.account_id = a.account_id;""")
    for database in DATABASES.values():
        sql("postgres", f"create database {database} template {TEMPLATE}")
    print("원장", sql(TEMPLATE, "select count(*) from ledger_entries"), "줄, 계좌", len(accounts(TEMPLATE)))


def settle(database):
    sql(database, "vacuum analyze")
    sql(database, "checkpoint")


def p(times, percent):
    return sorted(times)[max(0, math.ceil(len(times) * percent / 100) - 1)]


def one(jars):
    medians, failed = {name: {kind: [] for kind in KINDS} for name in jars}, 0
    for turn in range(3):
        for name in list(jars) if turn % 2 == 0 else list(jars)[::-1]:
            settle(DATABASES[name])
            mine, other = accounts(DATABASES[name])[:2]
            with Server(jars[name], DATABASES[name]):
                client = Client("perf1")
                for _ in range(100):
                    for kind in KINDS:
                        client.send(kind, mine, other)
                times = {kind: [] for kind in KINDS}
                for _ in range(1_000):
                    for kind in KINDS:
                        status, _, elapsed = client.send(kind, mine, other)
                        failed += status not in (200, 201)
                        times[kind].append(elapsed)
            for kind in KINDS:
                medians[name][kind].append(statistics.median(times[kind]))
            print(f"{turn + 1}회 {name}: " + ", ".join(f"{k} 중앙값 {statistics.median(t):.2f}ms p95 {p(t, 95):.2f}ms" for k, t in times.items()), flush=True)
    slow = False
    for kind in KINDS:
        before, after = (statistics.median(medians[name][kind]) for name in jars)
        slow |= after - before > 1
        print(f"{kind}: {before:.2f}ms → {after:.2f}ms ({after - before:+.2f}ms, 기준 +1ms 이하)")
    return slow or failed > 0, failed


# 앞뒤로 대칭이라 시간에 따라 기계가 느려지거나 빨라져도 두 쪽에 똑같이 들어간다.
ORDER = [0, 1, 1, 0, 0, 1, 1, 0, 0, 1, 1, 0]
SLICE, GUARD = 11, 1


def person(number, people, start, queue):
    """준비 실행(서버마다 10초 이상) 뒤 차례대로 서버를 바꿔 보낸다."""
    clients, result, turn = [Client(f"perf{number + 1}", PORT + side) for side in (0, 1)], [], number
    while (now := time.time()) < start + SLICE * len(ORDER):
        slot, inside = divmod(now - start, SLICE)
        # 준비하는 동안은 두 서버에 번갈아 보낸다.
        side = ORDER[int(slot)] if now >= start else turn // 3 % 2
        kind, other = KINDS[turn % 3], (number + 1 + turn % (PEOPLE - 1)) % PEOPLE
        status, _, elapsed = clients[side].send(kind, people[number], people[other])
        if now >= start and inside >= GUARD:
            result.append((side, kind, status, elapsed))
        turn += 1
    queue.put(result)


def load(sides, titles):
    """두 서버에 60초씩 보낸 결과."""
    for _, database in sides:
        settle(database)
    people = accounts(sides[0][1])
    with Server(*sides[0], port=PORT), Server(*sides[1], port=PORT + 1):
        start, queue = time.time() + 25, multiprocessing.Queue()
        workers = [multiprocessing.Process(target=person, args=(n, people, start, queue)) for n in range(PEOPLE)]
        for worker in workers:
            worker.start()
        results = [row for _ in workers for row in queue.get()]
        for worker in workers:
            worker.join()
    done = [summarize([row for row in results if row[0] == side], title) for side, title in enumerate(titles)]
    return [summary for summary, _ in done], sum(failures for _, failures in done)


def summarize(mine, title):
    wrong = sum(status not in (200, 201) for _, _, status, _ in mine)
    times = {kind: [e for _, k, _, e in mine if k == kind] for kind in KINDS}
    summary = {"처리량": len(mine) / 60, **{kind: p(t, 95) for kind, t in times.items()}}
    print(f"{title}: 보냄 {len(mine)}, 성공 {len(mine) - wrong}, 실패 {wrong}, 초당 {summary['처리량']:.0f}건, "
          + ", ".join(f"{k} p50 {p(t, 50):.1f} p95 {p(t, 95):.1f} p99 {p(t, 99):.1f}ms" for k, t in times.items()), flush=True)
    return summary, wrong


def medians(*sides):
    """3회의 중앙값과 그 차이(%)."""
    before, after = ({key: statistics.median(row[key] for row in side) for key in side[0]} for side in sides)
    return before, after, {key: (after[key] / before[key] - 1) * 100 for key in before}


def judge(before, after, diff, noise, failed):
    for key in diff:
        print(f"{key}: {before[key]:.1f} → {after[key]:.1f} ({diff[key]:+.1f}%, 기준 {'-10% 이상' if key == '처리량' else '+10% 이하'})")
    slow = diff["처리량"] < -10 or any(diff[kind] > 10 for kind in KINDS)
    return slow or failed > 0 or max(map(abs, noise.values())) > 10, failed


def compare(sides, names):
    failed, rows = 0, ([], [])
    for turn in range(3):
        # 먼저 시작하는 쪽도 번갈아 바꾼다.
        order = [0, 1] if turn % 2 == 0 else [1, 0]
        summaries, failures = load([sides[i] for i in order], [f"{turn + 1}회 {names[i]}" for i in order])
        for i, summary in zip(order, summaries):
            rows[i].append(summary)
        failed += failures
    return *medians(*rows), failed


def person_alone(number, people, start, queue):
    client, result, turn = Client(f"perf{number + 1}"), [], number
    while (now := time.time()) < start + 60:
        kind, other = KINDS[turn % 3], (number + 1 + turn % (PEOPLE - 1)) % PEOPLE
        status, _, elapsed = client.send(kind, people[number], people[other])
        if now >= start:
            result.append((0, kind, status, elapsed))
        turn += 1
    queue.put(result)


def turns(jars):
    """서버를 하나씩 띄운다. 회차 사이에 기계 속도가 변하면 그대로 결과에 섞인다."""
    failed = 0

    def alone(name, title):
        nonlocal failed
        settle(DATABASES[name])
        people = accounts(DATABASES[name])
        with Server(jars[name], DATABASES[name]):
            start, queue = time.time() + 12, multiprocessing.Queue()
            workers = [multiprocessing.Process(target=person_alone, args=(n, people, start, queue)) for n in range(PEOPLE)]
            for worker in workers:
                worker.start()
            results = [row for _ in workers for row in queue.get()]
            for worker in workers:
                worker.join()
        summary, failures = summarize(results, title)
        failed += failures
        return summary

    same = [alone("직전", f"같은 빌드 {'가나'[turn % 2]}") for turn in range(6)]
    *_, noise = medians(same[::2], same[1::2])
    print("같은 빌드끼리의 차이(%):", {k: round(v, 1) for k, v in noise.items()}, flush=True)
    rows = {name: [] for name in jars}
    for turn in range(3):
        for name in list(jars) if turn % 2 == 0 else list(jars)[::-1]:
            rows[name].append(alone(name, f"{turn + 1}회 {name}"))
    return judge(*medians(*rows.values()), noise, failed)


def many(jars):
    same = "jbank_perf_same"
    sql("postgres", f"drop database if exists {same}")
    sql("postgres", f"create database {same} template {DATABASES['직전']}")
    *_, noise, failed = compare([(jars["직전"], DATABASES["직전"]), (jars["직전"], same)], ["같은 빌드 가", "같은 빌드 나"])
    print("같은 빌드끼리의 차이(%):", {k: round(v, 1) for k, v in noise.items()}, flush=True)
    before, after, diff, failures = compare([(jars[name], DATABASES[name]) for name in jars], list(jars))
    return judge(before, after, diff, noise, failed + failures)


def check(database, accounting):
    """서버를 끌 때 아직 반영하지 않은 입금이 남을 수 있어 대사와 같은 식으로 비교한다."""
    wrong = sql(database, """select count(*) from accounts a left join (select account_id, sum(case entry_type when 'CREDIT' then amount else -amount end) as total
        from ledger_entries group by 1) s using (account_id) where a.current_balance_cache <> coalesce(s.total, 0)""")
    books = sql(database, """select (select sum(case when (account_code in ('CASH', 'INTEREST_EXPENSE')) then closing_balance else -closing_balance end)
            from daily_closing_balances) = 0
        and (select sum(case entry_type when 'DEBIT' then amount else -amount end) from accounting_entries e, daily_closings c where e.occurred_at >= c.period_end) = 0""") if accounting else "-"
    print(f"{database}: 잔액이 원장과 다른 계좌 {wrong}개, 모든 계정의 차변=대변 {books}")
    return wrong != "0" or books not in ("t", "-")


if __name__ == "__main__":
    if sys.argv[1] == "prepare":
        prepare(sys.argv[2])
        sys.exit()
    builds = {"직전": sys.argv[2], "직후": sys.argv[3]}
    bad, failures = {"one": one, "many": many, "turns": turns}[sys.argv[1]](builds)
    print("실패", failures)
    bad |= check(DATABASES["직전"], False)
    bad |= check(DATABASES["직후"], True)
    print("기준 미달" if bad else "기준 충족")
    sys.exit(bad)
