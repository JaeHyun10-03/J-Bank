-- 원장 대사에 은행 쪽 기록과 마감의 검사를 더한다(docs/adr/0021). 이 검사가 없던 때의 결과와 이전 버전이 남기는 결과는 비워 둔다.
-- 0으로 채우면 검사해서 맞은 것처럼 보인다.
ALTER TABLE reconciliation_runs
    -- 기초잔액 뒤 모든 계정의 차변 합과 대변 합
    ADD COLUMN gl_debit_total NUMERIC(25, 2),
    ADD COLUMN gl_credit_total NUMERIC(25, 2),
    -- 정기예금 잔액과 가입 중인 계약의 합
    ADD COLUMN time_deposit_balance NUMERIC(25, 2),
    ADD COLUMN active_contract_total NUMERIC(25, 2),
    -- 마지막 마감의 보통예금 잔액과 그 시각까지의 원장 합
    ADD COLUMN closed_deposit_balance NUMERIC(25, 2),
    ADD COLUMN closed_ledger_total NUMERIC(25, 2),
    -- 다음 마감에 들어갈 늦은 기록. closed_ledger_total에는 넣지 않는다.
    ADD COLUMN pending_late_entry_count BIGINT;
