#!/usr/bin/env bash
# V19~V33이나 V34~V36을 처음 배포하기 전에 운영 서버에서 ec2-user로 한 번 돌린다. DB를 백업하고 읽기 조회만 한다.
# 회계 런북 1절의 확인과 같은 내용을 개인정보 없이 건수와 금액 합계로 보여준다. [1]~[3]이 0이 아니면 배포하지 않는다.
# 사용법: bash predeploy-check.sh. 표준 입력으로 넘기지 않는다(docker compose exec -T가 뒷부분을 삼킨다).
set -euo pipefail

cd /opt/jbank/infra/compose
dc() { docker compose -f docker-compose.prod.yml "$@"; }
tail -n 1 /var/log/jbank/boot.log
( umask 077; dc exec -T postgres pg_dump -U jbank -Fc jbank < /dev/null > ~/jbank-before-merge.dump ) && ls -lh ~/jbank-before-merge.dump
dc exec -T postgres psql -U jbank -d jbank <<'SQL'
\echo [1] 도는 배치 - 0이어야 함
SELECT count(*) FROM batch_job_execution WHERE status IN ('STARTING', 'STARTED', 'STOPPING');
\echo [2] 잔액이 원장과 다른 계좌 - 0이어야 함
SELECT count(*) FROM accounts a
WHERE a.current_balance_cache <> (SELECT coalesce(sum(CASE entry_type WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
                                  FROM ledger_entries le WHERE le.account_id = a.account_id);
\echo [3] 완료되지 않은 거래의 원장 - 0이어야 함
SELECT count(*) FROM ledger_entries le JOIN transactions t USING (transaction_id) WHERE t.status <> 'COMPLETED';
\echo [4] 원금을 받지 못한 만기 계약
SELECT count(*), coalesce(sum(subscription_amount), 0) AS amount FROM product_contracts c
WHERE status = 'MATURED' AND NOT EXISTS (
    SELECT 1 FROM transactions t
    WHERE t.idempotency_key = 'PRINCIPAL-' || c.contract_id AND t.transaction_type = 'MATURITY_PRINCIPAL');
\echo [5] 돈이 빠지지 않은 가입 - 예금 기능(V34~V36)이 들어가면 지급이 보류된다
SELECT count(*), coalesce(sum(subscription_amount), 0) AS amount FROM product_contracts c
WHERE NOT EXISTS (
    SELECT 1 FROM transactions t
    WHERE t.idempotency_key = 'SUBSCRIBE-' || c.contract_id
      AND (t.transaction_type = 'SUBSCRIPTION' OR (t.transaction_type = 'WITHDRAWAL'
           AND t.from_account_id = c.account_id AND t.amount = c.subscription_amount)));
\echo [6] 보낸 쪽 원장이 없는 이체
SELECT count(*), coalesce(sum(t.amount), 0) AS amount FROM transactions t
WHERE t.transaction_type = 'TRANSFER' AND t.status = 'COMPLETED' AND NOT EXISTS (
    SELECT 1 FROM ledger_entries le WHERE le.transaction_id = t.transaction_id AND le.entry_type = 'DEBIT');
\echo [7] 감사로그와 원장의 줄 수
SELECT (SELECT count(*) FROM audit_log) AS audit_log, (SELECT count(*) FROM ledger_entries) AS ledger_entries;
SQL
