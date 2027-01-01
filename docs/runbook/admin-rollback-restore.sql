-- admin-rollback.sql을 실행했던 서버에 역할이 있는 버전을 다시 배포한 뒤 실행한다.
BEGIN;

UPDATE operators
SET status = 'ACTIVE'
WHERE operator_id IN (SELECT operator_id FROM admin_rollback_disabled_operators);

DROP TABLE admin_rollback_disabled_operators;

COMMIT;
