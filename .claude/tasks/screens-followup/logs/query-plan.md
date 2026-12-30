# 거래내역 실행 계획 비교

PostgreSQL 16, 고객 500명, 거래 10만 건(취소·인증 대기 각 2%), 같은 자료에서 조건만 바꿨다. 각 SQL을 한 번 실행한 뒤 두 번째 실행을 쟀다. `before`는 `from = 7 or to = 7`, `after`는 받는 쪽에 `status = 'COMPLETED'`를 더한 것이다.

목록은 기본키 역순 인덱스, 건수는 보낸 계좌·받는 계좌 인덱스를 전후 모두 쓴다. 거래 테이블 전체 스캔은 없다. 실행 시간은 목록 0.48ms → 0.55ms, 건수 0.54ms → 0.47ms로, 한 번 잰 값이라 차이로 보지 않는다.

```
== before select t.* f
 Limit  (cost=0.29..228.48 rows=20 width=488) (actual time=0.031..0.462 rows=20 loops=1)
         Join Filter: (p.transaction_id = t.transaction_id)
         ->  Index Scan Backward using transactions_pkey on transactions t  (cost=0.29..4536.29 rows=398 width=488) (actual time=0.028..0.448 rows=20 loops=1)
               Filter: ((from_account_id = 7) OR (to_account_id = 7))
               Rows Removed by Filter: 4975
         ->  Seq Scan on pending_credits p  (cost=0.00..0.00 rows=1 width=8) (actual time=0.000..0.000 rows=0 loops=20)
               Filter: ((applied_at IS NULL) AND (account_id = 7))
 Execution Time: 0.481 ms
== before select count
 Aggregate  (cost=912.31..912.32 rows=1 width=8) (actual time=0.515..0.516 rows=1 loops=1)
         Join Filter: (p.transaction_id = t.transaction_id)
         ->  Bitmap Heap Scan on transactions t  (cost=20.02..906.34 rows=398 width=8) (actual time=0.067..0.365 rows=400 loops=1)
                     ->  Bitmap Index Scan on idx_transactions_from_account_id_transaction_id  (cost=0.00..9.91 rows=199 width=0) (actual time=0.017..0.017 rows=200 loops=1)
                     ->  Bitmap Index Scan on idx_transactions_to_account_id_transaction_id  (cost=0.00..9.91 rows=199 width=0) (actual time=0.018..0.018 rows=200 loops=1)
         ->  Seq Scan on pending_credits p  (cost=0.00..0.00 rows=1 width=8) (actual time=0.000..0.000 rows=0 loops=400)
               Filter: ((applied_at IS NULL) AND (account_id = 7))
 Execution Time: 0.535 ms
== after select t.* f
 Limit  (cost=0.29..245.98 rows=20 width=488) (actual time=0.030..0.532 rows=20 loops=1)
         Join Filter: (p.transaction_id = t.transaction_id)
         ->  Index Scan Backward using transactions_pkey on transactions t  (cost=0.29..4786.29 rows=390 width=488) (actual time=0.028..0.519 rows=20 loops=1)
               Filter: ((from_account_id = 7) OR ((to_account_id = 7) AND ((status)::text = 'COMPLETED'::text)))
               Rows Removed by Filter: 4975
         ->  Seq Scan on pending_credits p  (cost=0.00..0.00 rows=1 width=8) (actual time=0.000..0.000 rows=0 loops=20)
               Filter: ((applied_at IS NULL) AND (account_id = 7))
 Execution Time: 0.547 ms
== after select count
 Aggregate  (cost=913.18..913.19 rows=1 width=8) (actual time=0.453..0.454 rows=1 loops=1)
         Join Filter: (p.transaction_id = t.transaction_id)
         ->  Bitmap Heap Scan on transactions t  (cost=20.02..907.33 rows=390 width=8) (actual time=0.067..0.317 rows=392 loops=1)
               Filter: ((from_account_id = 7) OR ((to_account_id = 7) AND ((status)::text = 'COMPLETED'::text)))
               Rows Removed by Filter: 8
                     ->  Bitmap Index Scan on idx_transactions_from_account_id_transaction_id  (cost=0.00..9.91 rows=199 width=0) (actual time=0.014..0.015 rows=200 loops=1)
                     ->  Bitmap Index Scan on idx_transactions_to_account_id_transaction_id  (cost=0.00..9.91 rows=199 width=0) (actual time=0.015..0.016 rows=200 loops=1)
         ->  Seq Scan on pending_credits p  (cost=0.00..0.00 rows=1 width=8) (actual time=0.000..0.000 rows=0 loops=392)
               Filter: ((applied_at IS NULL) AND (account_id = 7))
 Execution Time: 0.473 ms
```
