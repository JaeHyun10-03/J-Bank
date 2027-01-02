"""요청 기록 한 줄이 이체에 더하는 시간(PERF-06·07).

같은 DB에서 요청 기록을 넣기 직전과 직후의 빌드를 번갈아 띄워, 한 명이 이체를 1,000번씩 보낸다. 3회 되풀이한다.
  python3 perf-transfer.py <직전 jar> <직후 jar>
DB_URL 등 api가 읽는 환경변수는 그대로 물려준다.
"""
import http.client, json, os, statistics, subprocess, sys, time, uuid

PORT, WARMUP, CALLS, ROUNDS = 18081, 100, 1_000, 3
PG = ["docker", "exec", "compose-postgres-1", "psql", "-U", "jbank", "-d", os.environ.get("PERF_DB", "jbank_e2e"), "-tAc"]


def sql(text):
    return subprocess.run([*PG, text], capture_output=True, text=True, check=True).stdout.strip()


class Client:
    def __init__(self):
        self.connection, self.cookies = http.client.HTTPConnection("localhost", PORT), {}

    def call(self, method, path, body=None, headers=None):
        headers = {"Content-Type": "application/json", "Cookie": "; ".join(f"{k}={v}" for k, v in self.cookies.items()), **(headers or {})}
        if "XSRF-TOKEN" in self.cookies:
            headers["X-CSRF-TOKEN"] = self.cookies["XSRF-TOKEN"]
        started = time.perf_counter()
        self.connection.request(method, path, json.dumps(body) if body else None, headers)
        response = self.connection.getresponse()
        data = response.read()
        elapsed = time.perf_counter() - started
        for header in response.headers.get_all("Set-Cookie") or []:
            name, value = header.split(";")[0].split("=", 1)
            self.cookies[name] = value
        return response.status, data, elapsed


def run(jar):
    log = open(f"{jar}.log", "a")
    process = subprocess.Popen(["java", "-jar", jar, f"--server.port={PORT}"], stdout=log, stderr=log)
    try:
        client = Client()
        for _ in range(90):
            try:
                if client.call("GET", "/readyz")[0] == 200:
                    break
            except OSError:
                client = Client()
                time.sleep(1)
        time.sleep(3)
        status, data, _ = client.call("POST", "/api/v1/auth/login", {"loginId": "kim01", "password": "seed-password-1234"})
        assert status == 200, data
        source = sql("select account_number from accounts a join customers c using (customer_id) where login_id='kim01' and a.status='ACTIVE' order by account_id limit 1")
        target = sql("select account_number from accounts a join customers c using (customer_id) where login_id='lee01' and a.status='ACTIVE' order by account_id limit 1")
        times, failures = [], 0
        for number in range(WARMUP + CALLS):
            status, data, elapsed = client.call(
                "POST", "/api/v1/transfers",
                {"fromAccountNumber": source, "toAccountNumber": target, "amount": "1.00"},
                {"Idempotency-Key": str(uuid.uuid4())})
            failures += status not in (200, 201)
            if number >= WARMUP:
                times.append(elapsed * 1000)
        if failures:
            print(data)
        return times, failures
    finally:
        process.terminate()
        process.wait()


def main():
    jars = {"직전": sys.argv[1], "직후": sys.argv[2]}
    medians, failed = {name: [] for name in jars}, 0
    for turn in range(ROUNDS):
        order = list(jars) if turn % 2 == 0 else list(jars)[::-1]
        for name in order:
            times, failures = run(jars[name])
            failed += failures
            medians[name].append(statistics.median(times))
            print(f"{turn + 1}회 {name}: 중앙값 {statistics.median(times):.2f}ms, p95 {sorted(times)[949]:.2f}ms, 실패 {failures}", flush=True)
    before, after = (statistics.median(medians[name]) for name in jars)
    # 서버를 끌 때 아직 반영하지 않은 입금이 남을 수 있다. 대사와 같은 식으로 비교한다.
    ledger = sql(
        "select coalesce(sum(case when l.entry_type='DEBIT' then l.amount else -l.amount end), 0)"
        " = (select coalesce(sum(amount), 0) from pending_credits where applied_at is null)"
        " from ledger_entries l join transactions t using (transaction_id) where t.transaction_type='TRANSFER'")
    print(f"중앙값의 중앙값: 직전 {before:.2f}ms → 직후 {after:.2f}ms (증가 {after - before:+.2f}ms, 기준 1ms 이하), 실패 {failed}, 이체 차변=대변+미반영 {ledger}")
    raise SystemExit(after - before > 1 or failed > 0 or ledger != "t")


main()
