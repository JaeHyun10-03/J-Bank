package com.jbank.admin.dto;

import com.jbank.customer.domain.CustomerRiskAssessmentHistory;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import java.time.OffsetDateTime;

/** 고객확인 등급과 그때 고객이 밝힌 거래 목적·자금 출처. */
public record AdminGradeHistory(
    KycGrade kycGrade,
    RiskLevel amlRiskLevel,
    String transactionPurpose,
    String fundSource,
    String assessedBy,
    OffsetDateTime assessedAt) {

  public static AdminGradeHistory from(CustomerRiskAssessmentHistory history) {
    return new AdminGradeHistory(
        history.getKycGrade(),
        history.getAmlRiskLevel(),
        history.getTransactionPurpose(),
        history.getFundSource(),
        history.getAssessedBy(),
        history.getAssessedAt());
  }

  @Override
  public String toString() {
    return "AdminGradeHistory[kycGrade="
        + kycGrade
        + ", amlRiskLevel="
        + amlRiskLevel
        + ", transactionPurpose=***, fundSource=***]";
  }
}
