package com.jbank.admin.dto;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record AdminAccountDetail(
    String accountId,
    String accountNumber,
    AccountType accountType,
    AccountStatus status,
    BigDecimal balance,
    BigDecimal holdAmount,
    BigDecimal availableBalance,
    OffsetDateTime openedAt,
    OffsetDateTime closedAt,
    String customerId,
    String customerName) {

  public static AdminAccountDetail of(Account account, String customerName) {
    return new AdminAccountDetail(
        String.valueOf(account.getAccountId()),
        account.getAccountNumber(),
        account.getAccountType(),
        account.getStatus(),
        account.getCurrentBalanceCache(),
        account.getHoldAmount(),
        account.getAvailableBalance(),
        account.getOpenedAt(),
        account.getClosedAt(),
        String.valueOf(account.getCustomerId()),
        customerName);
  }

  @Override
  public String toString() {
    return "AdminAccountDetail[accountId=" + accountId + ", status=" + status + ", 나머지=***]";
  }
}
