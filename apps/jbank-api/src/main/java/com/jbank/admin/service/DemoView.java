package com.jbank.admin.service;

import static com.jbank.common.masking.PersonalDataMask.loginId;
import static com.jbank.common.masking.PersonalDataMask.name;
import static com.jbank.common.masking.PersonalDataMask.number;

import com.jbank.admin.dto.AdminAccountDetail;
import com.jbank.admin.dto.AdminAccountSummary;
import com.jbank.admin.dto.AdminCtrReport;
import com.jbank.admin.dto.AdminCustomerDetail;
import com.jbank.admin.dto.AdminCustomerSummary;
import com.jbank.admin.dto.AdminGradeHistory;
import com.jbank.admin.dto.AdminReleaseRequest;
import com.jbank.admin.dto.AdminSuspiciousTransaction;
import com.jbank.admin.dto.AdminTransaction;
import com.jbank.common.masking.PersonalDataMask;
import com.jbank.support.audit.dto.AuditLogResponse;
import java.time.LocalDate;

/**
 * 체험 계정에 보여줄 값으로 바꾼다. 줄 값을 필드마다 하나씩 적어 새로 만들므로, 응답에 필드를 더하면 여기서 컴파일이 되지 않는다. 줄지 가릴지를 정하기 전에는 새 필드가
 * 나갈 수 없다.
 *
 * <p>사람이 쓴 글(사유·메모·주소)은 무엇이 들어 있을지 알 수 없어 일부를 가리지 않고 통째로 뺀다.
 */
final class DemoView {

  private DemoView() {}

  static AdminCustomerSummary customerSummary(AdminCustomerSummary row) {
    return new AdminCustomerSummary(
        row.customerId(),
        name(row.name()),
        loginId(row.loginId()),
        row.status(),
        row.kycGrade(),
        row.createdAt());
  }

  static AdminCustomerDetail customerDetail(AdminCustomerDetail row) {
    return new AdminCustomerDetail(
        row.customerId(),
        name(row.name()),
        loginId(row.loginId()),
        row.status(),
        row.birthDate() == null
            ? null
            : PersonalDataMask.birthDate(LocalDate.parse(row.birthDate())),
        number(row.phone()),
        null,
        null,
        row.kycGrade(),
        row.amlRiskLevel(),
        null,
        null,
        row.createdAt(),
        row.gradeHistory().stream().map(DemoView::gradeHistory).toList(),
        row.accounts().stream().map(DemoView::accountSummary).toList());
  }

  private static AdminGradeHistory gradeHistory(AdminGradeHistory row) {
    return new AdminGradeHistory(
        row.kycGrade(), row.amlRiskLevel(), null, null, null, row.assessedAt());
  }

  private static AdminAccountSummary accountSummary(AdminAccountSummary row) {
    return new AdminAccountSummary(
        row.accountId(),
        number(row.accountNumber()),
        row.accountType(),
        row.status(),
        row.balance(),
        row.openedAt());
  }

  static AdminAccountDetail accountDetail(AdminAccountDetail row) {
    return new AdminAccountDetail(
        row.accountId(),
        number(row.accountNumber()),
        row.accountType(),
        row.status(),
        row.balance(),
        row.holdAmount(),
        row.availableBalance(),
        row.openedAt(),
        row.closedAt(),
        row.customerId(),
        name(row.customerName()),
        row.latestReleaseRequest() == null ? null : releaseRequest(row.latestReleaseRequest()));
  }

  static AdminTransaction transaction(AdminTransaction row) {
    return new AdminTransaction(
        row.transactionId(),
        row.type(),
        row.status(),
        row.direction(),
        row.amount(),
        row.balanceAfter(),
        null,
        row.counterpartyAccountId(),
        number(row.counterpartyAccountNumber()),
        name(row.counterpartyName()),
        row.createdAt(),
        row.processedAt());
  }

  static AdminReleaseRequest releaseRequest(AdminReleaseRequest row) {
    return new AdminReleaseRequest(
        row.releaseRequestId(),
        row.status(),
        null,
        row.requestedBy(),
        loginId(row.requestedByLoginId()),
        row.requestedAt(),
        row.decidedBy(),
        loginId(row.decidedByLoginId()),
        row.decidedAt(),
        null,
        row.accountId(),
        number(row.accountNumber()),
        row.accountStatus(),
        row.customerId(),
        name(row.customerName()));
  }

  static AdminSuspiciousTransaction suspiciousTransaction(AdminSuspiciousTransaction row) {
    return new AdminSuspiciousTransaction(
        row.suspiciousTransactionId(),
        row.transactionId(),
        row.accountId(),
        number(row.accountNumber()),
        row.ruleType(),
        row.amount(),
        row.detail(), // 탐지 배치가 금액과 시각으로 만든 문장이라 개인정보가 없다.
        row.detectedAt(),
        row.status(),
        row.assignedTo(),
        loginId(row.assignedToLoginId()),
        row.assignedAt(),
        row.concludedBy(),
        loginId(row.concludedByLoginId()),
        row.concludedAt(),
        null);
  }

  static AdminCtrReport ctrReport(AdminCtrReport row) {
    return new AdminCtrReport(
        row.reportId(),
        row.customerId(),
        name(row.customerName()),
        row.accountId(),
        number(row.accountNumber()),
        row.transactionDate(),
        row.totalCashAmount(),
        row.status(),
        row.createdAt());
  }

  static AuditLogResponse auditLog(AuditLogResponse row) {
    return new AuditLogResponse(
        row.logId(),
        row.eventType(),
        row.actorType(),
        row.actorId(),
        row.targetType(),
        row.targetId(),
        null,
        row.occurredAt(),
        null);
  }
}
