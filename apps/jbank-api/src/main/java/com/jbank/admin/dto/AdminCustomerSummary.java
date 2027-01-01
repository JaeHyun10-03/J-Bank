package com.jbank.admin.dto;

import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.KycGrade;
import java.time.OffsetDateTime;

public record AdminCustomerSummary(
    String customerId,
    String name,
    String loginId,
    CustomerStatus status,
    KycGrade kycGrade,
    OffsetDateTime createdAt) {

  @Override
  public String toString() {
    return "AdminCustomerSummary[customerId=" + customerId + ", name=***, loginId=***]";
  }
}
