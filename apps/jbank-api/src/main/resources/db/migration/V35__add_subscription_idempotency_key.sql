-- 상품 가입의 멱등키. 응답이 끊긴 뒤 다시 보낸 가입이 두 번째 계약이 되지 않게 한다. 이전 버전이 넣는 계약에는 없다.
-- 키는 고객마다가 아니라 전체에서 하나다. 남의 키를 쓴 요청을 새 가입으로 받지 않고 거절해야 하기 때문이다.
ALTER TABLE product_contracts ADD COLUMN idempotency_key VARCHAR(64);
CREATE UNIQUE INDEX uk_product_contracts_idempotency_key ON product_contracts (idempotency_key);
