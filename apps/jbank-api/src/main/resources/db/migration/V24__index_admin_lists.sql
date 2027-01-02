-- 운영자 목록은 최신순으로 이어 받는다. 시각이 같은 행이 있어 번호까지 정렬 기준이므로 인덱스도 번호로 끝낸다.
-- 행위자·대상 조건에서도 시간순으로 바로 읽도록 조건 열을 앞에 둔다.
-- 감사로그가 많은 환경에서는 인덱스를 만드는 동안 쓰기(이체 포함)가 기다리므로 거래가 적은 시간에 배포한다.
CREATE INDEX idx_audit_log_occurred_at_log_id ON audit_log (occurred_at, log_id);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_id, occurred_at, log_id);
CREATE INDEX idx_audit_log_target_recent ON audit_log (target_id, occurred_at, log_id);
CREATE INDEX idx_suspicious_transactions_detected_at_id
    ON suspicious_transactions (detected_at, suspicious_transaction_id);

-- 위 인덱스가 대신한다. 이체마다 쓰는 표라 겹치는 인덱스를 남기지 않는다.
DROP INDEX idx_audit_log_occurred_at;
DROP INDEX idx_audit_log_target;
DROP INDEX idx_suspicious_transactions_detected_at;
