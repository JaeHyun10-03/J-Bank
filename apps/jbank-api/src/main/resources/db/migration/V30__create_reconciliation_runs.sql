-- 원장 대사를 실행할 때마다 결과를 한 건 남긴다. 로그는 15일 뒤에 지워지고, 남아 있어도 마지막 검사가 언제였는지 한눈에 알 수 없다.
CREATE TABLE reconciliation_runs (
    run_id BIGSERIAL PRIMARY KEY,
    finished_at TIMESTAMPTZ NOT NULL,
    checked_accounts INTEGER NOT NULL,
    mismatched_accounts INTEGER NOT NULL,
    -- 전 기간의 합이라 거래 한 건(19자리)보다 자릿수를 넉넉히 잡는다.
    transfer_debit_total NUMERIC(25, 2) NOT NULL,
    transfer_credit_total NUMERIC(25, 2) NOT NULL,
    unapplied_credit_total NUMERIC(25, 2) NOT NULL,
    transfer_balanced BOOLEAN NOT NULL,
    stale_credit_count BIGINT NOT NULL
);

-- 어긋난 계좌. 실행마다 최대 100건만 담는다.
-- 계좌 표를 참조하지 않는다. 외래 키를 걸면 저장할 때 계좌 행을 잠가 대사가 이체를 기다리게 한다.
CREATE TABLE reconciliation_mismatches (
    run_id BIGINT NOT NULL REFERENCES reconciliation_runs (run_id),
    account_id BIGINT NOT NULL,
    cached_balance NUMERIC(19, 2) NOT NULL,
    ledger_balance NUMERIC(25, 2) NOT NULL,
    PRIMARY KEY (run_id, account_id)
);
