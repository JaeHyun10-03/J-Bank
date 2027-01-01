-- 응답의 X-Request-Id와 같은 값. 감사로그에서 그 요청의 서버 로그를 찾을 때 쓴다. 배치·워커의 기록은 요청이 없어
-- 비어 있다. 기본값 없는 NULL 열이라 기존 행을 다시 쓰지 않는다.
ALTER TABLE audit_log ADD COLUMN request_id VARCHAR(36);

-- 요청 번호로 찾는 조회용. 번호가 없는 행은 넣지 않는다.
CREATE INDEX idx_audit_log_request_id ON audit_log (request_id) WHERE request_id IS NOT NULL;
