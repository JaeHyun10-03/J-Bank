-- 고액현금거래 목록은 거래일의 최신순으로 이어 받는다. 거래일이 같은 행이 있어 번호까지 정렬 기준이다.
-- 기존 유일 인덱스는 고객번호로 시작해 거래일 조건에 쓸 수 없다.
CREATE INDEX idx_ctr_report_queue_date ON ctr_report_queue (transaction_date, report_id);
