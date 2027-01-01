# 어드민 조회의 실행 계획

- 시험: `AdminQueryPlanIntegrationTest` (통과). 실제 API를 부르고 PostgreSQL 16의 `auto_explain`이 남긴 계획을 읽었다.
- 자료: 고객 10만, 계좌 10만, 거래 10만, 감사로그 30만(1년), 이상거래 5만(1년), 대기 중 해제 요청 5천.
- 기준: 순차 탐색이 없고, 표마다 읽은 줄(조건에 맞지 않아 버린 줄 포함)이 자료의 10% 이하.
- 결과: 초과 0건. "읽은 줄"은 한 쪽(20건)에 다음 쪽 확인용 1건을 더한 21이 보통이다.

| 요청 | 표 | 읽은 방법 | 읽은 줄 |
| --- | --- | --- | --- |
| 고객 최근 가입순 | customers | Index Scan customers_pkey | 21 |
| 고객번호 검색 | customers | Index Scan customers_pkey | 1 |
| 로그인ID 검색 | customers | Index Scan uk_customers_login_id | 1 |
| 계좌번호 검색 | customers | Index Scan customers_pkey uk_accounts_account_number | 1 |
| 계좌번호 검색 | accounts | Index Scan uk_accounts_account_number | 1 |
| 이름 검색(1%) | customers | Index Scan idx_customers_name_prefix | 250 |
| 이름 검색(10%) | customers | Index Scan customers_pkey | 719 |
| 이름 검색(없는 이름) | customers | Index Scan idx_customers_name_prefix | 0 |
| 고객 상세 | customers | Index Scan customers_pkey | 1 |
| 고객 상세 | accounts | Index Scan idx_accounts_customer_id | 1 |
| 거래가 적은 계좌 | accounts | Index Only Scan accounts_pkey | 1 |
| 거래가 적은 계좌 | transactions | Index Scan idx_transactions_from_account_id_transaction_id | 0 |
| 거래가 적은 계좌 | transactions | Bitmap Heap Scan idx_transactions_to_account_id_transaction_id | 1 |
| 거래가 많은 계좌 | accounts | Index Only Scan accounts_pkey | 1 |
| 거래가 많은 계좌 | transactions | Index Scan transactions_pkey | 401 |
| 거래가 많은 계좌 | transactions | Bitmap Heap Scan idx_transactions_to_account_id_transaction_id | 0 |
| 거래가 많은 계좌 | accounts | Index Scan accounts_pkey | 21 |
| 거래가 많은 계좌 | customers | Index Scan customers_pkey | 21 |
| 감사로그 기본 7일 | audit_log | Index Scan idx_audit_log_occurred_at_log_id | 21 |
| 감사로그 7일 중 드문 종류 | audit_log | Bitmap Heap Scan idx_audit_log_occurred_at_log_id | 5765 |
| 감사로그 행위자 92일 | audit_log | Index Scan idx_audit_log_actor | 21 |
| 감사로그 대상 92일 | audit_log | Bitmap Heap Scan idx_audit_log_target_recent | 7 |
| 감사로그 요청 번호 | audit_log | Index Scan idx_audit_log_request_id | 1 |
| 감사로그 중간부터 이어 받기 | audit_log | Index Scan idx_audit_log_occurred_at_log_id | 21 |
| 이상거래 전체 | suspicious_transactions | Index Scan idx_suspicious_transactions_detected_at_id | 21 |
| 이상거래 전체 | accounts | Index Scan accounts_pkey | 1 |
| 이상거래 미확인 | suspicious_transactions | Index Scan idx_suspicious_transactions_case | 21 |
| 이상거래 미확인 | accounts | Index Scan accounts_pkey | 1 |
| 이상거래 규칙 | suspicious_transactions | Index Scan idx_suspicious_transactions_detected_at_id | 201 |
| 이상거래 규칙 | accounts | Index Scan accounts_pkey | 1 |
| 이상거래 중간부터 이어 받기 | suspicious_transactions | Index Scan idx_suspicious_transactions_detected_at_id | 21 |
| 이상거래 중간부터 이어 받기 | accounts | Index Scan accounts_pkey | 1 |
| 해제 요청 | accounts | Index Scan accounts_pkey | 21 |
| 해제 요청 | customers | Index Scan customers_pkey | 21 |
| 요약 | suspicious_transactions | Index Only Scan idx_suspicious_transactions_case | 2500 |
| 요약 | accounts | Index Only Scan idx_accounts_suspended | 5000 |

가장 많이 읽는 것은 감사로그에서 드문 종류를 찾는 경우다. 종류 열에는 인덱스가 없어 기간 안의 기록을 모두 본다(7일이면 5,765줄).
이체할 때마다 쓰는 표라 인덱스를 더하지 않고 기간 상한(92일)으로 비용을 묶었다. 92일을 지정하면 그만큼(이 자료에서는 약 7만 5천 줄) 읽는다.
