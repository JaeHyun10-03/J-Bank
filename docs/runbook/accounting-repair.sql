-- 일마감이 MISMATCHED_ENTRIES로 막혔을 때 은행 쪽 기록(gl_entries)을 고객 원장에 맞춰 다시 만든다.
-- 은행 쪽 기록을 남기지 않는 이전 버전으로 되돌렸거나, 이전 버전의 배치가 배포와 겹쳤을 때 쓴다.
-- 고객 원장이나 입금 대기가 틀린 거래는 고치지 않는다. 절차와 확인 방법은 docs/runbook/accounting.md에 있다.
BEGIN;

-- 마감과 동시에 돌지 않게 한다. 고객의 거래는 막지 않는다.
LOCK TABLE daily_closings IN SHARE ROW EXCLUSIVE MODE;

-- 막힌 마감이 있을 때만 고친다. 백업에서 복원한 DB에서는 마감한 거래도 마감하지 않은 것처럼 보이므로 이 SQL을 쓸 수 없다.
-- 그때 마감은 CLOSED_PERIOD_CHANGED로 막힌다.
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM daily_closings
                   WHERE status = 'BLOCKED' AND blocked_reason = 'MISMATCHED_ENTRIES') THEN
        RAISE EXCEPTION '어긋난 거래로 막힌 마감이 없어 고치지 않습니다';
    END IF;
END
$$;

-- 아직 마감하지 않은 기록. 늦게 들어온 거래도 마감과 같은 스냅샷으로 가려낸다.
-- 일마감이 적어 둔 어긋난 거래는 100건까지라 대상을 정하는 데 쓰지 않는다.
CREATE TEMP TABLE open_entries ON COMMIT DROP AS
WITH last_closed AS MATERIALIZED (
    SELECT period_end, snapshot FROM daily_closings
    WHERE status = 'CLOSED' ORDER BY period_end DESC LIMIT 1
)
SELECT le.transaction_id,
       expected_gl_account(t.transaction_type, t.idempotency_key, t.from_account_id, t.amount,
           le.entry_type) AS account_code,
       le.entry_type, le.amount, le.occurred_at,
       -- 지급 기록이 있는 이자는 세금을 뗀 금액이 고객 원장에 있다. 기록이 없는 이자와 다른 거래는 뗀 세금이 없다.
       coalesce(p.income_tax + p.local_income_tax, 0) AS withholding_tax
FROM last_closed c
JOIN ledger_entries le
    ON le.occurred_at >= c.period_end OR NOT entry_visible_in(le.xmin, c.snapshot)
JOIN transactions t ON t.transaction_id = le.transaction_id
LEFT JOIN contract_payouts p ON p.interest_transaction_id = le.transaction_id
WHERE t.transaction_type <> 'TRANSFER'
  -- 한 거래에 고객 원장이 둘이면 고객 원장이 틀린 것이다. 어느 쪽이 맞는지 사람이 정해야 한다.
  AND NOT EXISTS (SELECT 1 FROM ledger_entries x
      WHERE x.account_id = le.account_id AND x.transaction_id = le.transaction_id
        AND x.entry_id <> le.entry_id)
  -- 지급 기록의 세후 이자가 고객이 받은 금액과 다르면 어느 쪽이 맞는지 알 수 없다. 역시 사람이 정해야 한다.
  AND (p.payout_id IS NULL OR p.gross_interest - p.income_tax - p.local_income_tax = le.amount);

-- 1. 있으면 안 되는 예수금 줄을 지운다. 계정이 예수금으로 잘못 적힌 줄이면 아래에서 맞는 계정으로 다시 만든다.
--    이체에 붙은 줄은 3번이 지운다.
DELETE FROM gl_entries gl
USING open_entries o
WHERE gl.transaction_id = o.transaction_id
  AND gl.account_code = 'WITHHOLDING_TAX'
  AND o.withholding_tax = 0;

-- 2. 거래의 은행 쪽 기록을 만들거나 고친다. 상대 계정 한 줄이고, 뗀 세금이 있으면 예수금 한 줄이 더 있다.
INSERT INTO gl_entries AS gl (transaction_id, account_code, entry_type, amount, occurred_at)
SELECT transaction_id, account_code, CASE entry_type WHEN 'DEBIT' THEN 'CREDIT' ELSE 'DEBIT' END,
       amount + withholding_tax, occurred_at
FROM open_entries
WHERE account_code IS NOT NULL
UNION ALL
SELECT transaction_id, 'WITHHOLDING_TAX', entry_type, withholding_tax, occurred_at
FROM open_entries
WHERE withholding_tax > 0
ORDER BY 1
ON CONFLICT (transaction_id, (account_code = 'WITHHOLDING_TAX')) DO UPDATE
SET account_code = excluded.account_code, entry_type = excluded.entry_type,
    amount = excluded.amount, occurred_at = excluded.occurred_at
WHERE (gl.account_code, gl.entry_type, gl.amount, gl.occurred_at)
    IS DISTINCT FROM (excluded.account_code, excluded.entry_type, excluded.amount, excluded.occurred_at);

-- 3. 이체에는 은행 쪽 기록이 없어야 한다. 그 기록 자신이 아직 마감되지 않았을 때만 지운다.
DELETE FROM gl_entries gl
USING transactions t, (
    SELECT period_end, snapshot FROM daily_closings
    WHERE status = 'CLOSED' ORDER BY period_end DESC LIMIT 1) c
WHERE t.transaction_id = gl.transaction_id
  AND t.transaction_type = 'TRANSFER'
  AND (gl.occurred_at >= c.period_end OR NOT entry_visible_in(gl.xmin, c.snapshot));

COMMIT;
