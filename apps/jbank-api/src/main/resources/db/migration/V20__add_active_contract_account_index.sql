-- 계좌 해지 때마다 그 계좌에 가입 중인 계약이 있는지 확인한다. 만기된 계약은 계속 쌓이므로 ACTIVE만 색인한다.
CREATE INDEX idx_product_contracts_active_account
    ON product_contracts (account_id)
    WHERE status = 'ACTIVE';
