"""어드민 로그 검색의 응답 시간과 Loki의 메모리(PERF-01·02).

운영과 같은 상한의 Loki에 하루 10만 줄씩 6일치를 넣고, 24시간 범위의 검색을 동시에 2건씩 보낸다.
  docker run -d --name perf-loki --memory 192m -e GOMEMLIMIT=160MiB -p 3101:3100 \
    -v $PWD/infra/compose/observability/loki.yml:/etc/loki/loki.yml:ro grafana/loki:3.7.8 -config.file=/etc/loki/loki.yml
  (api를 JBANK_LOKI_URL=http://localhost:3101, 포트 18080으로 띄운다)
  python3 perf-logs.py fill && python3 perf-logs.py measure
"""
import concurrent.futures, http.cookiejar, json, random, statistics, subprocess, sys, time
import urllib.error, urllib.request

LOKI, API, NAME = "http://localhost:3101", "http://localhost:18080/api/v1/admin", "perf-loki"
DAYS, PER_DAY, BATCH = 6, 100_000, 5_000
DAY = 86_400 * 10**9


def post(url, body, headers=None, opener=urllib.request):
    request = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json", **(headers or {})})
    call = opener.open if opener is not urllib.request else urllib.request.urlopen
    with call(request, timeout=30) as response:
        return response.read()


def line(rng, number):
    kind = rng.random()
    trace = "%08x-0000-4000-8000-%012x" % (rng.getrandbits(32), number)
    if kind < 0.05:
        return "postgres", "compose-postgres-1", f"2027-01-01 00:00:00.000 UTC [{number}] LOG:  process {number} acquired ShareLock on transaction {number} after 1003.1 ms"
    level, logger, message = "INFO", "jbank.request", f"GET /api/v1/accounts/{{accountId}} 200 {rng.randint(1, 90)}ms"
    stack = ""
    if kind < 0.055:
        level, logger, message = "ERROR", "com.jbank.global.exception.UnexpectedErrorLog", "예상하지 못한 오류: java.lang.IllegalStateException"
        frames = "\\n\\tat ".join(f"com.jbank.module{i}.Service{rng.randint(1, 99)}.run(Service.java:{i})" for i in range(60))
        stack = f',"error":{{"type":"java.lang.IllegalStateException","stack_trace":"java.lang.IllegalStateException\\n\\tat {frames}"}}'
    return "api", "compose-api-1", (
        f'{{"@timestamp":"2027-01-01T00:00:00.000Z","log":{{"level":"{level}","logger":"{logger}"}},"process":{{"pid":1,"thread":{{"name":"http-nio-8080-exec-{rng.randint(1, 200)}"}}}},'
        f'"service":{{"name":"jbank-api","node":{{}}}},"message":"{message}","traceId":"{trace}"{stack},"ecs":{{"version":"8.11"}}}}')


def fill():
    rng, end, started, size = random.Random(1), time.time_ns(), time.time(), 0
    total = DAYS * PER_DAY
    for begin in range(0, total, BATCH):
        streams = {}
        for number in range(begin, begin + BATCH):
            service, container, text = line(rng, number)
            at = end - DAYS * DAY + (number + 1) * (DAYS * DAY // total)
            streams.setdefault((service, container), []).append([str(at), text])
            size += len(text.encode())
        body = {"streams": [{"stream": {"service": s, "container": c}, "values": v} for (s, c), v in streams.items()]}
        while True:
            try:
                post(LOKI + "/loki/api/v1/push", body)
                break
            except urllib.error.HTTPError as error:
                if error.code != 429:
                    raise SystemExit(error.read().decode())
                time.sleep(0.5)  # 받는 속도의 상한
    print(f"{total:,}줄, {size / 1e6:.0f}MB를 {time.time() - started:.0f}초에 넣음")


def container(field):
    return subprocess.run(["docker", "inspect", "-f", field, NAME], capture_output=True, text=True).stdout.strip()


def peak():
    # cgroup v1과 v2의 위치가 다르다.
    container_id = container("{{.Id}}")
    for path in (f"/sys/fs/cgroup/memory/docker/{container_id}/memory.max_usage_in_bytes", f"/sys/fs/cgroup/docker/{container_id}/memory.peak"):
        try:
            return f"최대 {int(open(path).read()) / 2**20:.0f}MiB(파일 캐시 포함)"
        except OSError:
            continue
    return "최대값을 읽지 못함"


def measure():
    jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    post(API + "/auth/login", {"loginId": "e2e-admin", "password": "e2e-admin-password-1234"}, opener=opener)
    cookies = {c.name: c.value for c in jar}
    # 쿠키 저장소는 Secure 쿠키를 http로 보내지 않아 직접 싣는다.
    headers = {"X-CSRF-TOKEN": cookies["OPERATOR-XSRF-TOKEN"], "Cookie": "; ".join(f"{k}={v}" for k, v in cookies.items())}
    now = time.time()
    iso = lambda t: time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime(t))

    def search(job):
        number, condition = job
        day = number % DAYS  # 날마다 돌아가며 찾아 캐시만 재지 않는다
        body = {**condition, "from": iso(now - (day + 1) * 86_400), "to": iso(now - day * 86_400)}
        started = time.perf_counter()
        try:
            content = json.loads(post(API + "/server-logs/search", body, headers))["data"]["content"]
            return time.perf_counter() - started, len(content), None
        except urllib.error.HTTPError as error:
            return time.perf_counter() - started, 0, error.code

    failed = False
    memory = []
    for name, condition in [("걸리는 줄이 없는 검색어", {"keyword": "걸리지-않는-검색어"}), ("등급이 오류인 줄", {"minimumLevel": "ERROR"})]:
        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            list(pool.map(search, [(i, condition) for i in range(3)]))
            results = []
            for result in pool.map(search, [(i, condition) for i in range(60)]):
                results.append(result)
            memory.append(subprocess.run(["docker", "stats", "--no-stream", "--format", "{{.MemUsage}}", NAME], capture_output=True, text=True).stdout.strip())
        times = sorted(r[0] for r in results)
        errors = [r[2] for r in results if r[2]]
        p95 = times[int(len(times) * 0.95) - 1]
        failed |= p95 > 3 or bool(errors)
        print(f"{name}: {len(times)}회(동시 2건) 중앙값 {statistics.median(times) * 1000:.0f}ms, p95 {p95 * 1000:.0f}ms, 최대 {times[-1] * 1000:.0f}ms, 오류 {errors}, 받은 줄 {sorted({r[1] for r in results})}")
    oom, restarts, running = container("{{.State.OOMKilled}}"), container("{{.RestartCount}}"), container("{{.State.Running}}")
    failed |= (oom, restarts, running) != ("false", "0", "true")
    print(f"Loki: 메모리 {memory}, {peak()}, OOMKilled={oom}, 재시작={restarts}, 실행 중={running}")
    raise SystemExit(failed)


{"fill": fill, "measure": measure}[sys.argv[1]]()
