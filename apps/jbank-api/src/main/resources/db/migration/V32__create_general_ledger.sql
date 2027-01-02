-- 은행 쪽 계정과 일마감(docs/adr/0021).
--
-- 기초잔액은 "이 시각까지의 거래"와 "그 뒤의 거래"를 정확히 나눠야 한다. 돈을 옮기는 트랜잭션은 모두 계좌 행부터 잠그므로,
-- accounts 하나를 막으면 진행 중인 거래가 끝나기를 기다린 뒤 새 거래를 세울 수 있다. 여러 표를 차례로 막으면 쓰는 순서가 다른
-- 배치(가입은 계약을 먼저, 만기 지급은 나중에 쓴다)와 교착이 생길 수 있다.
LOCK TABLE accounts IN EXCLUSIVE MODE;

-- 은행 쪽 기록. 고객 원장(ledger_entries) 한 줄의 상대 계정이고 같은 트랜잭션에서 같은 금액·시각으로 남는다.
-- 이체는 양쪽이 모두 고객 계좌라 여기에 적지 않는다.
CREATE TABLE gl_entries (
    gl_entry_id BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT NOT NULL UNIQUE REFERENCES transactions (transaction_id),
    account_code VARCHAR(30) NOT NULL,
    entry_type VARCHAR(10) NOT NULL,
    amount NUMERIC(19, 2) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_gl_entries_account_code
        CHECK (account_code IN ('CASH', 'TIME_DEPOSIT', 'INTEREST_EXPENSE')),
    CONSTRAINT chk_gl_entries_entry_type CHECK (entry_type IN ('DEBIT', 'CREDIT')),
    CONSTRAINT chk_gl_entries_amount_positive CHECK (amount > 0)
);

-- 마감은 하루치만 읽는다. 두 표는 시각 순서로만 쌓이므로 BRIN으로 충분하고, 거래마다 드는 비용이 일반 인덱스보다 훨씬 작다.
-- autosummarize가 없으면 가장 최근 구간이 요약되지 않아 마감할 때마다 통째로 읽는다.
CREATE INDEX idx_gl_entries_occurred_at ON gl_entries USING brin (occurred_at)
    WITH (autosummarize = on);
CREATE INDEX idx_ledger_entries_occurred_at ON ledger_entries USING brin (occurred_at)
    WITH (autosummarize = on);
-- 원장이 아예 없는 거래와 입금은 원장에서 찾을 수 없어 그 거래의 시각으로 찾는다.
CREATE INDEX idx_transactions_processed_at ON transactions USING brin (processed_at)
    WITH (autosummarize = on);
CREATE INDEX idx_pending_credits_applied_at ON pending_credits USING brin (applied_at)
    WITH (autosummarize = on);

-- 하루의 마감. 기초잔액(OPENING)도 끝 시각을 가진 첫 마감이다.
CREATE TABLE daily_closings (
    closing_id BIGSERIAL PRIMARY KEY,
    closing_type VARCHAR(10) NOT NULL,
    closing_date DATE NOT NULL,
    status VARCHAR(10) NOT NULL,
    -- 기초잔액은 그때까지의 전부라 시작이 없다.
    period_start TIMESTAMPTZ,
    period_end TIMESTAMPTZ NOT NULL,
    -- 마감이 본 시점. 이 시점에 보이지 않던 거래가 나중에 나타나면 늦게 들어온 거래다. 시각만으로는 마감이 본 것과 못 본 것을
    -- 나눌 수 없다. 막힌 날은 아무것도 확정하지 않으므로 남기지 않는다.
    snapshot PG_SNAPSHOT,
    blocked_reason VARCHAR(30),
    mismatch_count BIGINT NOT NULL DEFAULT 0,
    late_entry_count BIGINT NOT NULL DEFAULT 0,
    finished_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT chk_daily_closings_type CHECK (closing_type IN ('OPENING', 'DAILY')),
    CONSTRAINT chk_daily_closings_status CHECK (
        (status = 'CLOSED' AND snapshot IS NOT NULL AND blocked_reason IS NULL)
        OR (status = 'BLOCKED' AND snapshot IS NULL AND blocked_reason IS NOT NULL))
);
-- 낮에 적용하면 그날에 기초잔액과 마감이 하나씩 있다. 하루에 마감은 하나라는 규칙은 DAILY에만 건다.
CREATE UNIQUE INDEX uk_daily_closings_date ON daily_closings (closing_date)
    WHERE closing_type = 'DAILY';
CREATE UNIQUE INDEX uk_daily_closings_opening ON daily_closings (closing_type)
    WHERE closing_type = 'OPENING';

-- 잔액은 계정이 늘어나는 쪽을 양수로 적는다. 차변·대변에는 늦게 들어온 거래가 들어 있고, 그 몫을 따로 적는다.
CREATE TABLE daily_closing_balances (
    closing_id BIGINT NOT NULL REFERENCES daily_closings (closing_id),
    account_code VARCHAR(30) NOT NULL,
    opening_balance NUMERIC(25, 2) NOT NULL,
    debit_total NUMERIC(25, 2) NOT NULL,
    credit_total NUMERIC(25, 2) NOT NULL,
    closing_balance NUMERIC(25, 2) NOT NULL,
    late_debit_total NUMERIC(25, 2) NOT NULL DEFAULT 0,
    late_credit_total NUMERIC(25, 2) NOT NULL DEFAULT 0,
    PRIMARY KEY (closing_id, account_code)
);

-- 막힌 날의 어긋난 거래. 최대 100건만 담고 전체 건수는 daily_closings에 적는다.
CREATE TABLE daily_closing_mismatches (
    closing_id BIGINT NOT NULL REFERENCES daily_closings (closing_id),
    transaction_id BIGINT NOT NULL,
    reason VARCHAR(40) NOT NULL,
    PRIMARY KEY (closing_id, transaction_id)
);

-- 이 마감에 넣은 늦은 기록. 이체는 차변과 대변의 시각이 달라 거래가 아니라 기록 한 줄이 단위다.
CREATE TABLE daily_closing_late_entries (
    closing_id BIGINT NOT NULL REFERENCES daily_closings (closing_id),
    source VARCHAR(10) NOT NULL,
    entry_id BIGINT NOT NULL,
    transaction_id BIGINT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (source, entry_id),
    CONSTRAINT chk_daily_closing_late_entries_source CHECK (source IN ('CUSTOMER', 'BANK'))
);
CREATE INDEX idx_daily_closing_late_entries_closing ON daily_closing_late_entries (closing_id);

-- 상품 가입의 정의. 이전 버전은 가입을 WITHDRAWAL로 적었다. 키 형식을 제한하기 전에는 고객이 같은 키로 다른 금액을 출금할 수
-- 있었으므로 계좌와 금액까지 계약과 같아야 가입이다. TransactionRepository.sumCashByAccount에도 같은 정의가 있다.
CREATE FUNCTION is_subscription(type VARCHAR, key VARCHAR, from_account BIGINT, tx_amount NUMERIC)
    RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
SELECT type = 'SUBSCRIPTION' OR (type = 'WITHDRAWAL' AND key LIKE 'SUBSCRIBE-%' AND EXISTS (
    SELECT 1 FROM product_contracts c
    WHERE key = 'SUBSCRIBE-' || c.contract_id
      AND c.account_id = from_account
      AND c.subscription_amount = tx_amount))
$$;

-- 고객 원장 한 줄의 상대 계정. 마감의 판정과 복구 SQL이 함께 쓴다. 거래 종류와 차·대변이 맞지 않거나 이체이면 NULL이다.
CREATE FUNCTION expected_gl_account(
    type VARCHAR, key VARCHAR, from_account BIGINT, tx_amount NUMERIC, ledger_entry_type VARCHAR)
    RETURNS VARCHAR LANGUAGE sql STABLE AS $$
SELECT CASE
    WHEN ledger_entry_type = 'CREDIT' THEN
        CASE type WHEN 'DEPOSIT' THEN 'CASH' WHEN 'INTEREST' THEN 'INTEREST_EXPENSE'
                  WHEN 'MATURITY_PRINCIPAL' THEN 'TIME_DEPOSIT' END
    WHEN is_subscription(type, key, from_account, tx_amount) THEN 'TIME_DEPOSIT'
    WHEN type = 'WITHDRAWAL' THEN 'CASH'
END
$$;

-- 모든 계정의 기록을 한 모양으로 본다. 이체 미결제는 줄이 따로 없고 고객 원장의 상대로 계산한다. 보낸 쪽의 차변이 생길 때 늘고
-- 받는 쪽의 대변이 생길 때 준다. inserted_by는 그 행을 넣은 트랜잭션의 번호다.
CREATE VIEW accounting_entries AS
SELECT 'CUSTOMER' AS source, entry_id, transaction_id, 'DEMAND_DEPOSIT' AS account_code,
       entry_type, amount, occurred_at, xmin AS inserted_by
FROM ledger_entries
UNION ALL
SELECT 'CUSTOMER', le.entry_id, le.transaction_id, 'TRANSFER_CLEARING',
       CASE le.entry_type WHEN 'DEBIT' THEN 'CREDIT' ELSE 'DEBIT' END, pc.amount, le.occurred_at, le.xmin
FROM ledger_entries le
JOIN pending_credits pc ON pc.transaction_id = le.transaction_id
UNION ALL
SELECT 'BANK', gl_entry_id, transaction_id, account_code, entry_type, amount, occurred_at, xmin
FROM gl_entries;

-- 지금의 64비트 트랜잭션 번호. OFFSET 0이 있어야 플래너가 식을 펼치지 않아, 행이 아무리 많아도 한 번만 구한다.
CREATE VIEW current_transaction AS
SELECT pg_snapshot_xmax(pg_current_snapshot())::text::bigint AS xid OFFSET 0;

-- 그 스냅샷이 이 행을 봤는가. 행의 트랜잭션 번호는 32비트라 한 바퀴 돌면 다시 쓰이므로, 지금 번호에서 거꾸로 센 64비트 번호로
-- 바꿔 비교한다. 행마다 부르므로 플래너가 펼칠 수 있게 식 하나로 쓴다. current_xid에는 current_transaction의 값을 넣는다.
CREATE FUNCTION entry_visible_in(inserted_by XID, seen PG_SNAPSHOT, current_xid BIGINT)
    RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
SELECT pg_visible_in_snapshot(
    (current_xid - ((current_xid - inserted_by::text::bigint) & 4294967295))::text::xid8, seen)
$$;

-- 몇 줄만 비교하는 곳에서 쓴다.
CREATE FUNCTION entry_visible_in(inserted_by XID, seen PG_SNAPSHOT)
    RETURNS BOOLEAN LANGUAGE sql STABLE AS $$
SELECT entry_visible_in(inserted_by, seen, pg_snapshot_xmax(pg_current_snapshot())::text::bigint)
$$;

-- 기초잔액. 계정마다 따로 구하고, 차변과 대변이 다르면 그 차이를 현금에 섞지 않고 SUSPENSE에 드러낸다.
WITH cutoff AS MATERIALIZED (
    -- now()는 이 마이그레이션이 시작한 시각이다. 막기를 기다리는 사이 끝난 거래가 두 번 들어가지 않게 지금의 시각을 쓴다.
    SELECT clock_timestamp() AS at
), customer AS (
    SELECT le.entry_type, le.amount, le.transaction_id, t.transaction_type, t.idempotency_key,
           t.from_account_id, t.amount AS transaction_amount
    FROM ledger_entries le
    JOIN transactions t ON t.transaction_id = le.transaction_id
    WHERE t.status = 'COMPLETED'
), totals AS (
    SELECT
        (SELECT coalesce(sum(CASE entry_type WHEN 'CREDIT' THEN amount ELSE -amount END), 0)
         FROM customer) AS demand_deposit,
        (SELECT coalesce(sum(amount), 0) FROM pending_credits WHERE applied_at IS NULL) AS clearing,
        (SELECT coalesce(sum(subscription_amount), 0) FROM product_contracts
         WHERE status = 'ACTIVE') AS time_deposit,
        -- 예전 만기 배치는 이자만 주고 계약을 끝냈다. 고객에게 줄 돈이므로 숨기지 않고 미지급금으로 잡는다.
        (SELECT coalesce(sum(c.subscription_amount), 0) FROM product_contracts c
         WHERE c.status = 'MATURED' AND NOT EXISTS (
             SELECT 1 FROM transactions t
             WHERE t.idempotency_key = 'PRINCIPAL-' || c.contract_id
               AND t.transaction_type = 'MATURITY_PRINCIPAL')) AS unpaid_principal,
        (SELECT coalesce(sum(amount), 0) FROM customer
         WHERE transaction_type = 'INTEREST') AS paid_interest,
        (SELECT coalesce(sum(CASE transaction_type WHEN 'DEPOSIT' THEN amount ELSE -amount END), 0)
         FROM customer
         WHERE transaction_type = 'DEPOSIT' OR (transaction_type = 'WITHDRAWAL' AND NOT is_subscription(
             transaction_type, idempotency_key, from_account_id, transaction_amount))) AS cash
), opening AS (
    INSERT INTO daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
    SELECT 'OPENING', (at AT TIME ZONE 'Asia/Seoul')::date, 'CLOSED', at, pg_current_snapshot(), at
    FROM cutoff
    RETURNING closing_id
)
INSERT INTO daily_closing_balances
    (closing_id, account_code, opening_balance, debit_total, credit_total, closing_balance)
SELECT closing_id, account_code, 0, 0, 0, balance
FROM opening, totals, LATERAL (VALUES
    ('CASH', cash),
    ('DEMAND_DEPOSIT', demand_deposit),
    ('TRANSFER_CLEARING', clearing),
    ('TIME_DEPOSIT', time_deposit),
    ('INTEREST_EXPENSE', 0::numeric),
    ('UNPAID_PRINCIPAL', unpaid_principal),
    -- 이미 지급한 이자는 지난 비용이다. 자본이 그만큼 줄어든 것이라 음수다.
    ('RETAINED_EARNINGS', -paid_interest),
    ('SUSPENSE', cash + paid_interest - demand_deposit - clearing - time_deposit - unpaid_principal)
) AS balances (account_code, balance);
