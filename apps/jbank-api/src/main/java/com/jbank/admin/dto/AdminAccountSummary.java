package com.jbank.admin.dto;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record AdminAccountSummary(
    String accountId,
    String accountNumber,
    AccountType accountType,
    AccountStatus status,
    BigDecimal balance,
    OffsetDateTime openedAt) {

  public static AdminAccountSummary from(Account account) {
    return new AdminAccountSummary(
        String.valueOf(account.getAccountId()),
        account.getAccountNumber(),
        account.getAccountType(),
        account.getStatus(),
        account.getCurrentBalanceCache(),
        account.getOpenedAt());
  }

  @Override
  public String toString() {
    return "AdminAccountSummary[accountId="
        + accountId
        + ", accountNumber=***, status="
        + status
        + "]";
  }
}
