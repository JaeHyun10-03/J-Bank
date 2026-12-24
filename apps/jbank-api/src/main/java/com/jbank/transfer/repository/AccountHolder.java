package com.jbank.transfer.repository;

/** 거래내역에 보여줄 상대 계좌와 예금주. */
public record AccountHolder(Long accountId, String accountNumber, String recipientName) {

  @Override
  public String toString() {
    return "AccountHolder[accountId=" + accountId + ", accountNumber=***, recipientName=***]";
  }
}
