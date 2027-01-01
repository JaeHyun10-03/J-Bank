-- 어드민 역할(V25~V29)이 들어간 서버를 역할이 없는 이전 버전으로 되돌리기 직전에 실행한다.
-- 이전 버전은 사용 중인 운영자를 모두 관리자처럼 다룬다. 그대로 두면 조회 역할도 계좌를 정지하고 해제할 수 있다.
-- 절차와 다시 배포한 뒤의 복구는 docs/runbook/admin.md에 있다.
BEGIN;

-- 1. 이전 버전은 해제 요청을 모른다. 남겨 두면 다시 배포했을 때 낡은 요청이 승인될 수 있다.
UPDATE account_release_requests
SET status = 'CANCELLED', decided_at = now(), decision_reason = '이전 버전으로 되돌리며 닫았습니다'
WHERE status = 'PENDING';

-- 2. 지금 중지하는 운영자를 적어 둔다. 원래 중지돼 있던 계정을 나중에 잘못 되살리지 않기 위해서다.
CREATE TABLE admin_rollback_disabled_operators AS
SELECT operator_id FROM operators WHERE role <> 'ADMIN' AND status = 'ACTIVE';

-- 3. 관리자가 아닌 계정을 중지하고, 이미 준 토큰도 폐기한다.
UPDATE operators
SET status = 'DISABLED', token_version = token_version + 1
WHERE role <> 'ADMIN';

COMMIT;
