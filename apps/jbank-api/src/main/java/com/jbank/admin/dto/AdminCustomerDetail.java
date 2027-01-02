package com.jbank.admin.dto;

import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.OffsetDateTime;
import java.util.List;

/** 고객 상세. 주민등록번호는 어떤 형태로도 넣지 않는다. */
public record AdminCustomerDetail(
    String customerId,
    String name,
    String loginId,
    CustomerStatus status,
    @Schema(description = "생년월일(YYYY-MM-DD). 체험 계정에는 연도만") String birthDate,
    String phone,
    String address,
    String occupation,
    KycGrade kycGrade,
    RiskLevel amlRiskLevel,
    String transactionPurpose,
    String fundSource,
    OffsetDateTime createdAt,
    List<AdminGradeHistory> gradeHistory,
    List<AdminAccountSummary> accounts) {

  public static AdminCustomerDetail of(
      Customer customer, List<AdminGradeHistory> gradeHistory, List<AdminAccountSummary> accounts) {
    return new AdminCustomerDetail(
        String.valueOf(customer.getCustomerId()),
        customer.getName(),
        customer.getLoginId(),
        customer.getStatus(),
        customer.getBirthDate() == null ? null : customer.getBirthDate().toString(),
        customer.getPhone(),
        customer.getAddress(),
        customer.getOccupation(),
        customer.getKycGrade(),
        customer.getAmlRiskLevel(),
        customer.getTransactionPurpose(),
        customer.getFundSource(),
        customer.getCreatedAt(),
        gradeHistory,
        accounts);
  }

  @Override
  public String toString() {
    return "AdminCustomerDetail[customerId=" + customerId + ", 나머지=***]";
  }
}
