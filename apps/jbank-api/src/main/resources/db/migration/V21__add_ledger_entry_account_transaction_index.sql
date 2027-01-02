-- 거래내역이 한 페이지의 거래들에 대한 이 계좌의 거래 뒤 잔액을 원장에서 찾는다. 원장에는 기본키 외에 인덱스가 없어
-- 전체를 훑게 된다.
CREATE INDEX idx_ledger_entries_account_id_transaction_id
    ON ledger_entries (account_id, transaction_id);
