-- 이자 원천징수와 계약의 지급 기록(docs/adr/0022).

-- 계약마다 돈을 돌려준 기록. 한 계약은 한 번만 지급한다. 이 표가 생기기 전에 지급한 계약에는 만들지 않는다.
-- 이자 거래의 장부는 세후 금액만 고객 원장에 남으므로, 마감과 복구는 여기서 세전 이자와 세금을 찾는다.
CREATE TABLE contract_payouts (
    payout_id BIGSERIAL PRIMARY KEY,
    contract_id BIGINT NOT NULL UNIQUE REFERENCES product_contracts (contract_id),
    payout_type VARCHAR(20) NOT NULL,
    principal NUMERIC(19, 2) NOT NULL,
    -- 이자를 계산한 금리와 날수, 세전 이자와 세금. 이자를 예전에 지급하고 원금만 남은 계약이면 모두 비운다. 0은 이자가 0원이라는 뜻이다.
    applied_rate NUMERIC(7, 6),
    held_days INT,
    gross_interest NUMERIC(19, 2),
    income_tax NUMERIC(19, 2),
    local_income_tax NUMERIC(19, 2),
    -- 받은 계좌. 가입 계좌가 해지됐으면 가입 계좌와 다르다.
    account_id BIGINT NOT NULL REFERENCES accounts (account_id),
    paid_at TIMESTAMPTZ NOT NULL,
    principal_transaction_id BIGINT NOT NULL UNIQUE REFERENCES transactions (transaction_id),
    interest_transaction_id BIGINT UNIQUE REFERENCES transactions (transaction_id),
    -- 고객이 요청한 지급의 멱등키. 배치가 지급했으면 없다.
    idempotency_key VARCHAR(64) UNIQUE,
    CONSTRAINT chk_contract_payouts_type CHECK (payout_type IN ('MATURITY', 'EARLY_TERMINATION', 'UNPAID')),
    CONSTRAINT chk_contract_payouts_principal CHECK (principal > 0),
    CONSTRAINT chk_contract_payouts_interest CHECK (
        num_nulls(applied_rate, held_days, gross_interest, income_tax, local_income_tax) IN (0, 5)
        AND income_tax >= 0 AND local_income_tax >= 0 AND gross_interest >= income_tax + local_income_tax
        AND (interest_transaction_id IS NOT NULL) = (coalesce(gross_interest, 0) > 0))
);

-- 이자를 지급하면 은행 쪽 기록이 이자비용과 예수금 두 줄이 된다. 거래마다 예수금이 아닌 줄 하나, 예수금 줄 하나까지만 받는다.
-- 새 인덱스를 먼저 만들고 이전 제약을 뗀다. 이 사이에는 표가 잠겨 있어 다른 거래가 끼지 못한다.
CREATE UNIQUE INDEX uk_gl_entries_transaction
    ON gl_entries (transaction_id, (account_code = 'WITHHOLDING_TAX'));
ALTER TABLE gl_entries
    DROP CONSTRAINT gl_entries_transaction_id_key,
    DROP CONSTRAINT chk_gl_entries_account_code,
    ADD CONSTRAINT chk_gl_entries_account_code CHECK (account_code IN
        ('CASH', 'TIME_DEPOSIT', 'WITHHOLDING_TAX', 'INTEREST_EXPENSE', 'UNPAID_PRINCIPAL'));

-- 고객 원장 한 줄의 상대 계정. 중도해지 원금과, 만기 처리됐지만 받지 못한 원금을 더한다. 예수금 줄은 지급 기록으로 따로 맞춘다.
CREATE OR REPLACE FUNCTION expected_gl_account(
    type VARCHAR, key VARCHAR, from_account BIGINT, tx_amount NUMERIC, ledger_entry_type VARCHAR)
    RETURNS VARCHAR LANGUAGE sql STABLE AS $$
SELECT CASE
    WHEN ledger_entry_type = 'CREDIT' THEN
        CASE type WHEN 'DEPOSIT' THEN 'CASH' WHEN 'INTEREST' THEN 'INTEREST_EXPENSE'
                  WHEN 'MATURITY_PRINCIPAL' THEN 'TIME_DEPOSIT' WHEN 'TERMINATED_PRINCIPAL' THEN 'TIME_DEPOSIT'
                  WHEN 'UNPAID_PRINCIPAL' THEN 'UNPAID_PRINCIPAL' END
    WHEN is_subscription(type, key, from_account, tx_amount) THEN 'TIME_DEPOSIT'
    WHEN type = 'WITHDRAWAL' THEN 'CASH'
END
$$;
