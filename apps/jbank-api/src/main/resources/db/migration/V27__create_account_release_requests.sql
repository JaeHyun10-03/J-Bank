-- 정지·휴면 계좌의 해제는 요청한 사람과 승인한 사람이 달라야 한다. 애플리케이션이 확인하지만, 승인 기록 자체가 규칙을
-- 어길 수 없도록 DB 제약으로도 막는다.
CREATE TABLE account_release_requests (
    release_request_id BIGSERIAL PRIMARY KEY,
    account_id BIGINT NOT NULL REFERENCES accounts (account_id),
    status VARCHAR(20) NOT NULL,
    reason VARCHAR(200) NOT NULL,
    requested_by BIGINT NOT NULL REFERENCES operators (operator_id),
    requested_at TIMESTAMPTZ NOT NULL,
    -- 계좌 상태가 바뀌어 저절로 닫힌 요청은 처리한 사람이 없다.
    decided_by BIGINT REFERENCES operators (operator_id),
    decided_at TIMESTAMPTZ,
    decision_reason VARCHAR(200),
    CONSTRAINT chk_release_requests_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
    CONSTRAINT chk_release_requests_decided CHECK ((status = 'PENDING') = (decided_at IS NULL)),
    CONSTRAINT chk_release_requests_approver
        CHECK (status <> 'APPROVED' OR (decided_by IS NOT NULL AND decided_by <> requested_by))
);

-- 계좌당 대기 중인 요청은 하나뿐이다.
CREATE UNIQUE INDEX uk_release_requests_pending_account
    ON account_release_requests (account_id) WHERE status = 'PENDING';

-- 계좌 상세의 마지막 요청, 승인 목록의 상태별 최신순.
CREATE INDEX idx_release_requests_account ON account_release_requests (account_id, release_request_id);
CREATE INDEX idx_release_requests_status ON account_release_requests (status, release_request_id);

-- 요약 화면의 정지 계좌 수. 정지 계좌만 담아 작고, 잔액이 바뀔 때마다 갱신되지 않는다.
CREATE INDEX idx_accounts_suspended ON accounts (account_id) WHERE status = 'SUSPENDED';
