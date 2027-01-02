-- 운영자의 고객 이름 앞부분 검색용. 정렬 규칙(collation)과 무관하게 LIKE '김민%'가 인덱스를 쓰려면 이 연산자 클래스가 필요하다.
CREATE INDEX idx_customers_name_prefix ON customers (name text_pattern_ops, customer_id);
