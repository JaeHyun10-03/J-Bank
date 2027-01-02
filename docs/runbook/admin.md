# 어드민 배포·운영·되돌리기

어드민 역할과 해제 승인(ADR 0019)이 들어간 서버를 배포하고, 문제가 있으면 이전 버전으로 되돌리는 절차다.
명령은 호스트의 `/opt/jbank/infra/compose`에서 실행한다. 아래 `dc`는 `docker compose -f docker-compose.prod.yml`이다.

## 1. 배포 전

- 거래가 적은 시간에 한다. V24가 감사로그의 인덱스를 만드는 동안 이체를 포함한 쓰기가 기다린다. 기록이 많으면 먼저 건수를 본다.

  ```bash
  dc exec postgres psql -U jbank -d jbank -c "SELECT count(*) FROM audit_log"
  ```

- 운영자가 한 명도 없으면 `.env`에 `JBANK_OPERATOR_LOGIN_ID`와 `JBANK_OPERATOR_PASSWORD`를 넣는다. 계정이 만들어지면 비밀번호를 지운다.
- 방문자에게 화면을 보여주려면 `.env`에 `JBANK_OPERATOR_DEMO_LOGIN=true`를 넣는다. 누구나 비밀번호 없이 들어와 가린 값을 볼 수 있게 된다. 기본은 꺼짐이다.

## 2. 배포

1. 백엔드를 먼저 배포한다. V23~V31이 적용되고 기존 운영자는 모두 관리자가 된다.
2. 프론트를 배포한다. 순서가 바뀌면 그사이 `/admin` 화면이 오류를 보인다. 고객 화면에는 영향이 없다.
3. `/admin/login`으로 들어가 운영자를 한 명 더 추가한다. **해제는 두 사람이 있어야 한다.** 혼자면 정지한 계좌를 풀 수 없다.
4. `dc restart alloy`로 alloy를 다시 시작한다. 설정 파일만 바뀌어 저절로 적용되지 않는다. 로그 수집을 켜지 않은 서버(`COMPOSE_PROFILES`에 `logs`가 없음)면 건너뛴다. 이때 서버 로그 화면은 503이고 나머지는 그대로 동작한다.

확인:

- 요약 화면의 숫자 세 개와 원장 대사 상태가 나온다. 배포한 뒤 배치가 돌기 전에는 "기록 없음"이 맞다.
- 시험용 계좌를 정지하고 해제를 요청하면 내 화면에는 승인 버튼이 없고, 다른 운영자의 화면에는 있다.
- 감사로그에 방금 한 일이 내 번호와 함께 있고, 요청 번호를 누르면 그 요청의 서버 로그가 나온다.
- 서버 로그에서 24시간 범위로 걸리지 않을 검색어를 몇 번 찾은 뒤 Loki가 버티는지 본다. `true`가 나오거나 재시작 수가 늘었으면 메모리가 모자란 것이다. 관측 런북 4절로 로그 수집을 끈다.

  ```bash
  docker inspect -f '{{.State.OOMKilled}} {{.RestartCount}}' compose-loki-1; docker stats --no-stream compose-loki-1
  ```

- 다음 날 배치 현황에서 다섯 잡이 성공이고 원장 대사 결과가 한 건 늘었다.

배포한 첫날의 고액현금거래는 이전 버전이 더한 00:00~09:00과 겹쳐, 같은 거래가 두 기준일에 모두 들어갈 수 있다. 빠지는 거래는 없다.

## 3. 자주 있는 일

| 상황 | 할 일 |
| --- | --- |
| 운영자가 비밀번호를 잊거나 잠김 | 다른 관리자가 비밀번호를 초기화한다. 잠금도 풀린다 |
| 관리자가 혼자인데 잠김 | 30분 기다린다. 비밀번호를 잊었다면 화면으로 복구할 수 없으므로 관리자를 두 명 이상 둔다 |
| 체험을 바로 닫아야 함 | `.env`에서 `JBANK_OPERATOR_DEMO_LOGIN=false`로 바꾸고 `dc up -d api`. 이미 들어온 방문자도 다음 요청부터 거절된다 |
| 고객이 오류의 요청 번호를 알려줌 | 서버 로그의 "요청 번호"로 찾는다. 무엇을 했는지는 감사로그에서 같은 번호로 찾는다 |
| 요약에 배치 실패 경고 | 배치 현황에서 잡과 예외 종류를 보고, 서버 로그에서 종류를 배치로 골라 같은 시각을 찾는다. 원인을 고친 뒤 `bash run-batch.sh <잡> [--run-date 날짜]`로 다시 돌린다 |
| 요약에 일마감 경고 | [회계 런북](accounting.md) 3절 |
| 요약에 원장 대사 경고 | 상세에서 어긋난 계좌를 열어 거래내역을 본다. **잔액을 직접 고치지 않는다.** 원인을 찾은 뒤 `bash run-batch.sh ledgerReconciliationJob`으로 다시 확인한다 |
| 서버 로그가 503 | `dc ps loki`로 떠 있는지 본다. 로그가 꺼져 있어도 다른 기능은 그대로다 |
| 담당자가 그만둔 이상거래 | 관리자가 결론을 낸다. 담당자는 바꿀 수 없다 |

## 4. 이전 버전으로 되돌리기

이전 버전에는 역할이 없어 사용 중인 운영자를 모두 관리자처럼 다룬다. 그대로 되돌리면 조회 역할도 계좌를 정지하고 풀 수 있다.

1. `dc stop api`로 api를 멈춘다. SQL과 이미지 교체 사이에 새 운영자나 해제 요청이 생기지 않게 한다.
2. SQL을 실행한다. 대기 중인 해제 요청을 닫고, 관리자가 아닌 계정을 중지하고, 중지한 번호를 적어 둔다.

   ```bash
   dc exec -T postgres psql -v ON_ERROR_STOP=1 -U jbank -d jbank < ../../docs/runbook/admin-rollback.sql
   ```

   서버에 `docs/`가 없으면 파일 내용을 붙여 넣는다. 실패하면 하나도 바뀌지 않는다.
3. `IMAGE_TAG=<이전 태그> ./deploy.sh`

되돌린 동안의 제약:

- **관리자 혼자 정지 계좌를 풀 수 있다.** 사유도 남지 않는다.
- 인증번호를 기다리던 이체는 계좌를 정지해도 나갈 수 있다.
- SQL이 닫은 해제 요청과 중지한 계정은 감사로그에 남지 않는다. 언제 누가 왜 되돌렸는지 작업 기록에 따로 적는다.
- 고액현금거래의 하루가 다시 09:00부터가 되어, 되돌린 뒤 처음 처리하는 기준일의 00:00~09:00이 빠진다. 그 기준일(새 버전이 마지막으로 처리한 날의 다음 날)을 넣어 1천만 원 이상인 고객을 직접 찾는다.

  ```bash
  dc exec -T postgres psql -U jbank -d jbank -v day=2027-01-05 <<'SQL'
  SELECT a.customer_id, sum(t.amount) AS total
  FROM transactions t
  JOIN accounts a ON a.account_id = coalesce(t.from_account_id, t.to_account_id)
  WHERE t.transaction_type IN ('DEPOSIT', 'WITHDRAWAL') AND t.status = 'COMPLETED'
    AND NOT is_subscription(t.transaction_type, t.idempotency_key, t.from_account_id, t.amount)
    AND t.processed_at >= (:'day'::date)::timestamp AT TIME ZONE 'Asia/Seoul'
    AND t.processed_at < (:'day'::date + 1)::timestamp AT TIME ZONE 'Asia/Seoul'
  GROUP BY a.customer_id HAVING sum(t.amount) >= 10000000;
  SQL
  ```

- 원장 대사가 다시 첫 성공 뒤로는 검사하지 않는다. 되돌린 동안은 대사를 믿지 않는다.
- 추가된 열과 표는 지우지 않는다. 이전 버전은 무시하고 동작하며, 지우면 해제와 처리 기록이 사라진다.

## 5. 다시 배포한 뒤

새 버전이 뜬 것을 확인하고 실행한다. 되돌릴 때 중지한 계정만 되살아난다. 예전 로그인은 되살아나지 않는다.

```bash
dc exec -T postgres psql -v ON_ERROR_STOP=1 -U jbank -d jbank < ../../docs/runbook/admin-rollback-restore.sql
```

두 SQL은 `AdminMigrationIntegrationTest`가 저장소의 파일을 그대로 실행해 확인한다. 이전 버전의 서버를 실제로 띄워 본 것은 아니다.
