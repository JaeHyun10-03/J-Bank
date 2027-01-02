-- 체험 계정은 모두가 함께 쓰는 하나뿐이다.
CREATE UNIQUE INDEX uk_operators_demo ON operators (role) WHERE role = 'DEMO';
