# 회계 배포·마감·복구

은행 쪽 기록과 일마감(ADR 0021)이 들어간 서버를 배포하고, 마감이 막혔을 때 고치는 절차다.
명령은 호스트의 `/opt/jbank/infra/compose`에서 실행한다. 아래 `dc`는 `docker compose -f docker-compose.prod.yml`이다.

## 1. 배포 전

도는 배치가 없을 때 배포한다. 이전 버전의 만기이자 배치가 배포와 겹치면 은행 쪽 기록이 없는 거래가 생겨 그날 마감이 막힌다(4절로 고친다).

V32가 기초잔액을 만드는 동안 입금·출금·이체가 기다린다. 기다리는 시간은 원장 전체를 더하는 시간이다.

아래를 먼저 확인한다. 결과는 기초잔액에 그대로 들어간다.
처음 배포할 때는 백업까지 함께 하는 `docs/runbook/predeploy-check.sh`를 쓸 수 있다. 계약이나 거래의 번호가 필요하면 아래 조회를 쓴다.

```bash
dc exec -T postgres psql -U jbank -d jbank <<'SQL'
\echo 도는 배치: 0이어야 한다
SELECT count(*) FROM batch_job_execution WHERE status IN ('STARTING', 'STARTED', 'STOPPING');
\echo 잔액이 원장과 다른 계좌: 0이어야 한다. 있으면 원인을 찾은 뒤 배포한다
SELECT count(*) FROM accounts a
WHERE a.current_balance_cache <> (SELECT coalesce(sum(CASE entry_type WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                                  FROM ledger_entries le WHERE le.account_id = a.account_id);
\echo 완료되지 않은 거래의 원장: 0이어야 한다. 기초잔액에서 빠져 첫 마감이 막힌다. 있으면 원인을 찾은 뒤 배포한다
SELECT count(*) FROM ledger_entries le JOIN transactions t USING (transaction_id) WHERE t.status <> 'COMPLETED';
\echo 원금을 받지 못한 만기 계약: 기초잔액의 미지급 원금이 된다
SELECT contract_id, account_id, subscription_amount FROM product_contracts c
WHERE status = 'MATURED' AND NOT EXISTS (
    SELECT 1 FROM transactions t
    WHERE t.idempotency_key = 'PRINCIPAL-' || c.contract_id AND t.transaction_type = 'MATURITY_PRINCIPAL');
\echo 돈이 빠지지 않은 가입: 기초잔액의 원인 미상 차액이 되고, 예금 기능이 들어가면 지급이 보류된다
SELECT contract_id, account_id, subscription_amount FROM product_contracts c
WHERE NOT EXISTS (
    SELECT 1 FROM transactions t
    WHERE t.idempotency_key = 'SUBSCRIBE-' || c.contract_id
      AND (t.transaction_type = 'SUBSCRIPTION' OR (t.transaction_type = 'WITHDRAWAL'
           AND t.from_account_id = c.account_id AND t.amount = c.subscription_amount)));
\echo 보낸 쪽 원장이 없는 이체: 있으면 원인 미상 차액이 된다
SELECT t.transaction_id, t.amount FROM transactions t
WHERE t.transaction_type = 'TRANSFER' AND t.status = 'COMPLETED' AND NOT EXISTS (
    SELECT 1 FROM ledger_entries le WHERE le.transaction_id = t.transaction_id AND le.entry_type = 'DEBIT');
SQL
```

마지막 두 조회는 예전 결함으로 생긴 거래를 찾는다. 행이 있어도 배포할 수 있지만, 어느 금액이 왜 차액이 되는지 적어 둔다.

### 예금 기능(V34~V36)을 배포할 때

같은 조회를 다시 돌린다. 이번에는 결과의 뜻이 다르다.

| 조회 | 나오면 |
| --- | --- |
| 원금을 받지 못한 만기 계약 | 고객의 내 가입상품에 "받지 못한 돈"으로 나오고 직접 받을 수 있다 |
| 돈이 빠지지 않은 가입 | 만기·중도해지·미지급금 지급이 모두 보류되고 고객센터 문의를 안내한다. **푸는 기능이 없다.** 계약번호를 적어 두고 원인을 찾는다 |

- 가입 중인 계약의 금리와 기간은 배포하는 순간의 상품 값으로 고정된다. 상품의 금리를 바꿀 계획이 있으면 먼저 정한다.
- 이자에서 세금 15.4%를 떼기 시작한다. 이미 지급한 이자는 그대로다.
- 백엔드를 먼저 배포한다. 이전 화면도 가입 요청에 멱등키를 보내므로 그사이의 가입도 된다.

## 2. 배포

1. 백엔드를 배포한다. V32와 V33이 적용된다.
2. 프론트를 배포한다.
3. 기초잔액을 확인한다.

   ```bash
   dc exec -T postgres psql -U jbank -d jbank -c "
     SELECT account_code, closing_balance FROM daily_closing_balances
     JOIN daily_closings USING (closing_id) WHERE closing_type = 'OPENING' ORDER BY 1"
   ```

   `SUSPENSE`는 0원이 정상이다. 아니면 1절에서 찾은 거래의 합과 같은지 본다.

적용한 날 요약의 일마감은 "정상"이다. 다음 날 부팅 작업이 첫 마감을 한다. 어드민의 일마감에서 상태가 "마감"이고, 배치 현황에서 다섯 잡이 성공인지 본다.

## 3. 마감이 막혔을 때

요약에 "맞지 않는 거래가 있어 일마감이 막혔어요"가 나오면 일마감에서 그날을 연다. **마감 표의 금액을 직접 고치지 않는다.** 막힌 날은 고객의 거래를 막지 않는다.

| 화면의 이유 | 할 일 |
| --- | --- |
| 고객 원장과 은행 쪽 기록이 맞지 않는 거래 | 아래 표에서 어긋난 이유를 찾는다 |
| 모든 계정의 차변과 대변의 합이 다름 | 거래마다의 확인이 놓친 형태다. 코드의 결함일 가능성이 크므로 고치기 전에 그날의 계정별 금액과 거래를 남겨 둔다 |
| 이미 마감한 날의 기록이 바뀜 | 누가 원장을 고쳤거나 백업에서 복원한 DB다. 5절을 본다 |

| 어긋난 이유 | 할 일 |
| --- | --- |
| 은행 쪽 기록이 없음, 고객 원장과 다름, 이체에 은행 쪽 기록이 있음 | 4절의 SQL로 고친다 |
| 이자에서 뗀 세금이 지급 기록과 다름 | 4절의 SQL로 고친다. 지급 기록의 세후 금액이 고객 원장과도 다르면 SQL이 고치지 않는다. 고객이 받은 금액이 걸려 있으므로 감사로그와 서버 로그로 원인을 찾는다 |
| 고객 원장이 없음, 고객 원장이 둘 이상 | SQL로 고치지 않는다. 고객의 잔액이 걸려 있다. 감사로그와 서버 로그로 원인을 찾는다 |
| 이체의 원장이나 입금 대기가 어긋남 | 위와 같다. 받는 고객에게 돈이 두 번 들어갔거나 들어가지 않았는지부터 본다 |

어긋난 거래는 화면에 100건까지 나온다. 한 거래의 기록을 모두 보려면:

```bash
dc exec -T postgres psql -U jbank -d jbank -v tx=123 <<'SQL'
SELECT * FROM transactions WHERE transaction_id = :tx;
SELECT * FROM ledger_entries WHERE transaction_id = :tx;
SELECT * FROM gl_entries WHERE transaction_id = :tx;
SELECT * FROM pending_credits WHERE transaction_id = :tx;
SQL
```

원인을 고친 뒤 `bash run-batch.sh dailyClosingJob --run-date <어제>`로 다시 돌린다. 막힌 날부터 어제까지 이어서 마감한다.

"어제까지 중 마감하지 않은 날이 있어요"는 배치가 돌지 않은 것이다. 배치 현황에서 일마감의 실패를 확인하고 같은 명령으로 돌린다. 끝난 지 10분이 지나지 않은 날은 마감할 수 없다.

## 4. 은행 쪽 기록을 다시 만들기

이전 버전으로 되돌린 동안의 거래에는 은행 쪽 기록이 없다. [`accounting-repair.sql`](accounting-repair.sql)이 고객 원장과 가입 정의, 지급 기록으로 다시 만든다.

- 아직 마감하지 않은 거래만 고친다. 마감한 거래는 건드리지 않는다.
- 어긋난 거래로 막힌 마감이 있을 때만 실행된다. 없으면 오류가 나고 아무것도 바뀌지 않는다.
- 두 번 실행해도 결과가 같다.

```bash
dc exec -T postgres psql -v ON_ERROR_STOP=1 -U jbank -d jbank < ../../docs/runbook/accounting-repair.sql
bash run-batch.sh dailyClosingJob --run-date <어제>
```

실행한 사람과 이유는 감사로그에 남지 않는다. 작업 기록에 따로 적는다.

## 5. 백업에서 복원한 뒤

마감은 DB의 트랜잭션 번호로 늦은 거래를 가려낸다. 덤프에서 복원하면 번호가 새로 매겨져 비교할 수 없고, 마감은 잘못 더하는 대신 막힌다. 이때 4절의 SQL은 쓰지 않는다.

**막히지 않았다고 괜찮은 것은 아니다.** 복원한 DB의 번호가 마감할 때의 번호보다 작으면 막지만, 거래가 쌓여 번호가 그보다 커진 뒤에는 알아내지 못할 수 있다. 덤프에서 복원했으면 배치를 돌리기 전에 이 절차부터 한다.

복원한 시점의 값으로 기초잔액을 새로 만들어야 한다. 지금은 백업이 없어(`docs/11` 13번) 이 절차를 만들지도 시험하지도 않았다. 백업을 만들 때 함께 만든다.

## 6. 이전 버전으로 되돌리기

**상품 가입이 한 건이라도 저장된 뒤에는 되돌리지 않는다.** 이전 버전은 `SUBSCRIPTION`을 읽지 못해 그 계좌의 거래내역이 오류가 된다. 앞으로 고친다.

```bash
dc exec -T postgres psql -U jbank -d jbank -tAc "SELECT count(*) FROM transactions WHERE transaction_type = 'SUBSCRIPTION'"
```

예금 기능(V34~V36)이 들어간 버전에서 V33의 버전으로 되돌릴 때는 아래를 본다. **하나라도 0이 아니면 되돌리지 않는다.** 이전 버전은 새 거래 종류와 예수금 계정을 읽지 못한다. 새 버전이 마감하면 금액이 0원이어도 예수금 계정의 줄이 생긴다.

```bash
dc exec -T postgres psql -U jbank -d jbank <<'SQL'
\echo 새 거래 종류
SELECT count(*) FROM transactions WHERE transaction_type IN ('TERMINATED_PRINCIPAL', 'UNPAID_PRINCIPAL');
\echo 예수금과 미지급 원금의 은행 쪽 기록
SELECT count(*) FROM gl_entries WHERE account_code IN ('WITHHOLDING_TAX', 'UNPAID_PRINCIPAL');
\echo 새 버전의 마감
SELECT count(*) FROM daily_closing_balances WHERE account_code = 'WITHHOLDING_TAX';
SQL
```

모두 0건이면 도는 배치가 없을 때 `IMAGE_TAG=<이전 태그> ./deploy.sh`로 되돌린다. V32와 V33의 표는 지우지 않는다. 이전 버전은 무시하고 동작한다.

되돌린 동안:

- 입금·출금·만기 지급에 은행 쪽 기록이 남지 않는다. 다시 배포하면 마감이 막히고 4절로 고친다.
- 서버를 껐다 켜면 부팅 작업이 `main`의 최신 이미지로 다시 바꾼다. 되돌린 채로 두려면 `main`에서 먼저 되돌려 새 이미지를 만든다.
- 최신 이미지를 받지 못해 이전 버전으로 남으면 부팅 작업이 없는 배치 `dailyClosingJob`을 불러 실패한다. 나머지 배치는 돈다.

되돌린 동안의 상품 가입은 이전 버전이 출금으로 적는다. 가입 정의로 알아보므로 4절의 SQL이 정기예금으로 만든다.

복구 SQL은 `GlRepairIntegrationTest`와 e2e가 저장소의 파일을 그대로 실행해 확인한다. 이전 버전의 서버를 실제로 띄워 본 것은 아니다.
