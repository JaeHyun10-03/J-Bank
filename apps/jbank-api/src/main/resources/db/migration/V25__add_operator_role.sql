-- 운영자 역할. 지금까지 만든 운영자는 모든 운영 기능을 썼으므로 관리자로 채운다. 기본값은 권한이 가장 적은 조회라서,
-- 역할을 적지 않은 INSERT가 생겨도 넓은 권한이 열리지 않는다. 상수 기본값이라 기존 행을 다시 쓰지 않는다.
ALTER TABLE operators
    ADD COLUMN role VARCHAR(20) NOT NULL DEFAULT 'VIEWER',
    -- 관리자가 정해 준 임시 비밀번호를 본인이 바꿀 때까지 true다.
    ADD COLUMN password_change_required BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT chk_operators_role CHECK (role IN ('VIEWER', 'PROCESSOR', 'ADMIN', 'DEMO'));

UPDATE operators SET role = 'ADMIN';
