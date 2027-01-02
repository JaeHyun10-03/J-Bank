-- 가입할 때의 조건을 계약에 고정한다(docs/adr/0022). 지금까지는 만기 배치가 지급할 때의 상품 금리와 기간을 읽어, 상품을 바꾸면
-- 이미 가입한 고객의 이자도 바뀌었다.
--
-- 이전 버전은 이 열을 모르고 계약을 넣으므로 비어 있을 수 있다. 셋은 함께 있거나 함께 비어 있다.
ALTER TABLE product_contracts
    ADD COLUMN interest_rate NUMERIC(5, 4),
    ADD COLUMN contract_period_months INT,
    ADD COLUMN early_termination_rule VARCHAR(10),
    ADD CONSTRAINT chk_product_contracts_terms
        CHECK (num_nulls(interest_rate, contract_period_months, early_termination_rule) IN (0, 3));

-- 가입 중인 계약은 지금의 상품 조건으로 고정한다. 끝난 계약이 어떤 금리로 지급됐는지는 알 수 없으므로 지어내지 않고 비워 둔다.
-- 만기 시각은 고객에게 이미 알린 값이라 바꾸지 않는다.
UPDATE product_contracts c
SET interest_rate = p.interest_rate,
    contract_period_months = p.contract_period_months,
    early_termination_rule = 'V1'
FROM products p
WHERE p.product_code = c.product_code
  AND c.status = 'ACTIVE';
