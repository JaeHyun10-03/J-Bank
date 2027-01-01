-- 이상거래의 처리 상태. 기본값이 있어 이 열을 모르는 이전 버전의 탐지 배치도 계속 저장할 수 있고, 기존 행은 미확인으로 시작한다.
ALTER TABLE suspicious_transactions
    ADD COLUMN case_status VARCHAR(20) NOT NULL DEFAULT 'OPEN',
    ADD COLUMN assigned_to BIGINT REFERENCES operators (operator_id),
    ADD COLUMN assigned_at TIMESTAMPTZ,
    ADD COLUMN concluded_by BIGINT REFERENCES operators (operator_id),
    ADD COLUMN concluded_at TIMESTAMPTZ,
    ADD COLUMN conclusion_memo VARCHAR(500),
    ADD CONSTRAINT chk_suspicious_case_status
        CHECK (case_status IN ('OPEN', 'INVESTIGATING', 'CLEARED', 'CONFIRMED')),
    -- 맡은 사람 없이 확인 중이거나, 메모 없이 결론이 난 행이 생기지 않게 한다.
    ADD CONSTRAINT chk_suspicious_case_assigned CHECK ((case_status = 'OPEN') = (assigned_to IS NULL)),
    ADD CONSTRAINT chk_suspicious_case_concluded
        CHECK ((case_status IN ('CLEARED', 'CONFIRMED')) = (concluded_by IS NOT NULL AND conclusion_memo IS NOT NULL));

-- 처리 상태별 최신순 목록과 미확인 건수.
CREATE INDEX idx_suspicious_transactions_case
    ON suspicious_transactions (case_status, detected_at, suspicious_transaction_id);
