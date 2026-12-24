# 거래 10만 건에서의 실행 계획

`RecipientQueryPlanIntegrationTest`가 출력한 결과다. 고객 500명, 거래 10만 건, 원장 20만 건.

거래내역은 기본키를 뒤에서부터 읽다가 20건이 차면 멈춘다. 거래가 많았다가 오래 쉰 계좌는 멈추기까지 읽는 행이 늘 수 있다. 거래가 적은 계좌는 계좌별 인덱스(V13)를 쓴다.

```
                                                                          QUERY PLAN
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 Index Scan using idx_ledger_entries_account_id_transaction_id on ledger_entries  (cost=0.42..26.16 rows=1 width=54) (actual time=0.053..0.072 rows=5 loops=1)
   Index Cond: ((account_id = 7) AND (transaction_id = ANY ('{6,506,1006,1506,2006}'::bigint[])))
   Buffers: shared hit=26
 Planning:
   Buffers: shared hit=141
 Planning Time: 1.063 ms
 Execution Time: 0.155 ms
(7 rows)
```

```
                                                                                           QUERY PLAN
------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=622.64..622.65 rows=5 width=27) (actual time=1.421..1.425 rows=5 loops=1)
   Buffers: shared hit=230
   ->  Sort  (cost=622.64..623.14 rows=200 width=27) (actual time=1.419..1.422 rows=5 loops=1)
         Sort Key: (max(t.transaction_id)) DESC
         Sort Method: top-N heapsort  Memory: 25kB
         Buffers: shared hit=230
         ->  HashAggregate  (cost=617.32..619.32 rows=200 width=27) (actual time=1.345..1.366 rows=200 loops=1)
               Group Key: a.account_id, c.name
               Batches: 1  Memory Usage: 64kB
               Buffers: shared hit=227
               ->  Hash Join  (cost=50.95..615.82 rows=200 width=27) (actual time=0.339..1.256 rows=200 loops=1)
                     Hash Cond: (a.customer_id = c.customer_id)
                     Buffers: shared hit=227
                     ->  Hash Join  (cost=30.71..595.04 rows=200 width=28) (actual time=0.212..1.089 rows=200 loops=1)
                           Hash Cond: (t.to_account_id = a.account_id)
                           Buffers: shared hit=218
                           ->  Nested Loop  (cost=9.97..573.78 rows=200 width=16) (actual time=0.058..0.897 rows=200 loops=1)
                                 Buffers: shared hit=211
                                 ->  Seq Scan on accounts own  (cost=0.00..13.25 rows=1 width=8) (actual time=0.004..0.036 rows=1 loops=1)
                                       Filter: (customer_id = 7)
                                       Rows Removed by Filter: 499
                                       Buffers: shared hit=7
                                 ->  Bitmap Heap Scan on transactions t  (cost=9.97..558.53 rows=200 width=24) (actual time=0.052..0.840 rows=200 loops=1)
                                       Recheck Cond: (own.account_id = from_account_id)
                                       Filter: (((transaction_type)::text = 'TRANSFER'::text) AND ((status)::text = 'COMPLETED'::text))
                                       Heap Blocks: exact=200
                                       Buffers: shared hit=204
                                       ->  Bitmap Index Scan on idx_transactions_from_account_id_transaction_id  (cost=0.00..9.92 rows=200 width=0) (actual time=0.027..0.027 rows=200 loops=1)
                                             Index Cond: (from_account_id = own.account_id)
                                             Buffers: shared hit=4
                           ->  Hash  (cost=14.50..14.50 rows=499 width=20) (actual time=0.139..0.139 rows=499 loops=1)
                                 Buckets: 1024  Batches: 1  Memory Usage: 36kB
                                 Buffers: shared hit=7
                                 ->  Seq Scan on accounts a  (cost=0.00..14.50 rows=499 width=20) (actual time=0.003..0.078 rows=499 loops=1)
                                       Filter: ((customer_id <> 7) AND ((status)::text = 'ACTIVE'::text))
                                       Rows Removed by Filter: 1
                                       Buffers: shared hit=7
                     ->  Hash  (cost=14.00..14.00 rows=500 width=15) (actual time=0.115..0.115 rows=500 loops=1)
                           Buckets: 1024  Batches: 1  Memory Usage: 32kB
                           Buffers: shared hit=9
                           ->  Seq Scan on customers c  (cost=0.00..14.00 rows=500 width=15) (actual time=0.006..0.055 rows=500 loops=1)
                                 Buffers: shared hit=9
 Planning:
   Buffers: shared hit=337
 Planning Time: 2.293 ms
 Execution Time: 1.631 ms
(46 rows)
```

```
                                                                          QUERY PLAN
---------------------------------------------------------------------------------------------------------------------------------------------------------------
 Limit  (cost=0.29..227.91 rows=20 width=488) (actual time=0.059..0.587 rows=20 loops=1)
   Buffers: shared hit=102
   ->  Nested Loop Anti Join  (cost=0.29..4541.28 rows=399 width=488) (actual time=0.058..0.583 rows=20 loops=1)
         Join Filter: (p.transaction_id = t.transaction_id)
         Buffers: shared hit=102
         ->  Index Scan Backward using transactions_pkey on transactions t  (cost=0.29..4536.29 rows=399 width=488) (actual time=0.053..0.570 rows=20 loops=1)
               Filter: ((from_account_id = 7) OR (to_account_id = 7))
               Rows Removed by Filter: 4975
               Buffers: shared hit=102
         ->  Seq Scan on pending_credits p  (cost=0.00..0.00 rows=1 width=8) (actual time=0.000..0.000 rows=0 loops=20)
               Filter: ((applied_at IS NULL) AND (account_id = 7))
 Planning:
   Buffers: shared hit=251
 Planning Time: 1.287 ms
 Execution Time: 0.639 ms
(15 rows)
```
