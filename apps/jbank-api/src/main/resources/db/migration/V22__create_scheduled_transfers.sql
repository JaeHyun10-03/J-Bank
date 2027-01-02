-- 예약·자동이체 등록. 매달 반복은 다음 회차 하나만 next_due_date로 들고 있고, 지난 회차의 결과는 runs에 남긴다.
CREATE TABLE scheduled_transfers (
    scheduled_transfer_id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers (customer_id),
    from_account_id BIGINT NOT NULL REFERENCES accounts (account_id),
    to_account_id BIGINT NOT NULL REFERENCES accounts (account_id),
    amount NUMERIC(19, 2) NOT NULL,
    memo VARCHAR(200),
    repeat_type VARCHAR(10) NOT NULL,
    day_of_month INTEGER,
    start_date DATE NOT NULL,
    end_date DATE,
    status VARCHAR(20) NOT NULL,
    next_due_date DATE,
    next_run_at TIMESTAMPTZ,
    otp_expires_at TIMESTAMPTZ,
    -- 실행 대상이 된 시각. 비어 있으면 인증을 마치지 않아 시작된 적이 없는 예약이다.
    activated_at TIMESTAMPTZ,
    idempotency_key VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_scheduled_transfers_customer_key UNIQUE (customer_id, idempotency_key),
    CONSTRAINT chk_scheduled_transfers_amount_positive CHECK (amount > 0),
    CONSTRAINT chk_scheduled_transfers_accounts_differ CHECK (from_account_id <> to_account_id),
    CONSTRAINT chk_scheduled_transfers_status
        CHECK (status IN ('PENDING_OTP', 'ACTIVE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_scheduled_transfers_repeat
        CHECK ((repeat_type = 'ONCE' AND day_of_month IS NULL AND end_date IS NULL)
            OR (repeat_type = 'MONTHLY' AND day_of_month IS NOT NULL AND day_of_month BETWEEN 1 AND 31)),
    -- 실행 시각이 있는 예약은 시작된 것뿐이다. 인증 대기·취소된 예약이 실행 대상에 들어갈 수 없다.
    CONSTRAINT chk_scheduled_transfers_next_run
        CHECK ((status = 'ACTIVE') = (next_run_at IS NOT NULL)),
    CONSTRAINT chk_scheduled_transfers_otp
        CHECK (status <> 'PENDING_OTP' OR otp_expires_at IS NOT NULL)
);

CREATE INDEX idx_scheduled_transfers_customer
    ON scheduled_transfers (customer_id, scheduled_transfer_id);
-- 실행 워커가 기한이 된 예약만 찾는다. 끝난 예약이 쌓여도 커지지 않는다.
CREATE INDEX idx_scheduled_transfers_due ON scheduled_transfers (next_run_at)
    WHERE status = 'ACTIVE';
CREATE INDEX idx_scheduled_transfers_pending_otp ON scheduled_transfers (otp_expires_at)
    WHERE status = 'PENDING_OTP';
-- 계좌를 해지할 때 진행 중인 예약이 있는지 확인한다.
CREATE INDEX idx_scheduled_transfers_from_account ON scheduled_transfers (from_account_id)
    WHERE status IN ('ACTIVE', 'PENDING_OTP');

-- 회차별 실행 결과. (예약, 예정일)이 유일해 같은 회차가 두 번 만들어지지 않는다.
CREATE TABLE scheduled_transfer_runs (
    run_id BIGSERIAL PRIMARY KEY,
    scheduled_transfer_id BIGINT NOT NULL REFERENCES scheduled_transfers (scheduled_transfer_id),
    due_date DATE NOT NULL,
    status VARCHAR(20) NOT NULL,
    -- transactions.idempotency_key에 쓸 임의의 UUID. 추측할 수 있으면 고객이 같은 키로 먼저 거래를 만들 수 있다.
    transaction_key VARCHAR(64) NOT NULL UNIQUE,
    transaction_id BIGINT UNIQUE REFERENCES transactions (transaction_id),
    failure_code VARCHAR(60),
    first_attempted_at TIMESTAMPTZ NOT NULL,
    last_attempted_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_scheduled_transfer_runs_due UNIQUE (scheduled_transfer_id, due_date),
    CONSTRAINT chk_scheduled_transfer_runs_status
        CHECK (status IN ('RETRYING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    -- 성공한 회차에만 거래가 있다.
    CONSTRAINT chk_scheduled_transfer_runs_transaction
        CHECK ((status = 'SUCCEEDED') = (transaction_id IS NOT NULL))
);
