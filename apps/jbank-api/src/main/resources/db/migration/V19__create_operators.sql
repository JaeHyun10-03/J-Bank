-- 운영자는 고객과 다른 표·로그인으로 분리한다(ADR 0016). token_version은 토큰을 즉시 무효로 만드는 값이라
-- 로그아웃할 때마다 1씩 늘리고, 요청마다 토큰에 적힌 값과 비교한다.
CREATE TABLE operators (
    operator_id BIGSERIAL PRIMARY KEY,
    login_id VARCHAR(50) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(20) NOT NULL,
    token_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uk_operators_login_id UNIQUE (login_id),
    CONSTRAINT chk_operators_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);
