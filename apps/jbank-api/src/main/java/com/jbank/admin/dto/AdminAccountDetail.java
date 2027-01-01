package com.jbank.admin.dto;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import io.swagger.v3.oas.annotations.media.Schema;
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
    String customerName,
    @Schema(description = "가장 최근의 해제 요청. 없으면 null") AdminReleaseRequest latestReleaseRequest) {

  public static AdminAccountDetail of(
      Account account, String customerName, AdminReleaseRequest latestReleaseRequest) {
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
        customerName,
        latestReleaseRequest);
  }

  @Override
  public String toString() {
    return "AdminAccountDetail[accountId=" + accountId + ", status=" + status + ", 나머지=***]";
  }
}
