package com.jbank.support.audit;

import com.jbank.common.event.AccountStatusChangedEvent;
import com.jbank.common.event.AuditEvent;
import com.jbank.common.event.CustomerGradeChangedEvent;
import com.jbank.common.event.TransferCompletedEvent;
import com.jbank.global.filter.RequestTraceIdFilter;
import com.jbank.support.audit.domain.ActorType;
import com.jbank.support.audit.domain.AuditLog;
import com.jbank.support.audit.repository.AuditLogRepository;
import java.util.HashMap;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 감사 로그 리스너. 호출자의 트랜잭션에 참여해, 기록과 업무가 함께 커밋되거나 함께 되돌려진다. 기록에 실패하면 예외가 그대로 올라가 업무도 되돌려진다. 누가 무엇을 바꿨는지
 * 남지 않은 변경을 만들지 않기 위해서다.
 */
@Component
public class AuditLogListener {

  private final AuditLogRepository auditLogRepository;

  public AuditLogListener(AuditLogRepository auditLogRepository) {
    this.auditLogRepository = auditLogRepository;
  }

  @EventListener
  public void onAuditEvent(AuditEvent event) {
    auditLogRepository.save(
        new AuditLog(
            event.eventType(),
            ActorType.valueOf(event.actorType()),
            event.actorId(),
            event.targetType(),
            event.targetId(),
            event.detail(),
            event.occurredAt(),
            requestId()));
  }

  @EventListener
  public void onTransferCompleted(TransferCompletedEvent event) {
    auditLogRepository.save(
        new AuditLog(
            "TRANSFER_COMPLETED",
            ActorType.valueOf(event.actorType()),
            event.actorId(),
            "TRANSACTION",
            String.valueOf(event.transactionId()),
            Map.of(
                "fromAccountId", String.valueOf(event.fromAccountId()),
                "toAccountId", String.valueOf(event.toAccountId()),
                "amount", event.amount().toPlainString()),
            event.occurredAt(),
            requestId()));
  }

  @EventListener
  public void onAccountStatusChanged(AccountStatusChangedEvent event) {
    Map<String, Object> detail = new HashMap<>(event.context());
    detail.put("previousStatus", event.previousStatus());
    detail.put("newStatus", event.newStatus());
    auditLogRepository.save(
        new AuditLog(
            "ACCOUNT_STATUS_CHANGED",
            ActorType.valueOf(event.actorType()),
            event.actorId(),
            "ACCOUNT",
            String.valueOf(event.accountId()),
            detail,
            event.occurredAt(),
            requestId()));
  }

  @EventListener
  public void onCustomerGradeChanged(CustomerGradeChangedEvent event) {
    auditLogRepository.save(
        new AuditLog(
            "CUSTOMER_GRADE_CHANGED",
            ActorType.SYSTEM,
            event.assessedBy(),
            "CUSTOMER",
            String.valueOf(event.customerId()),
            Map.of(
                "previousKycGrade", event.previousKycGrade(),
                "newKycGrade", event.newKycGrade(),
                "previousAmlRiskLevel", event.previousAmlRiskLevel(),
                "newAmlRiskLevel", event.newAmlRiskLevel()),
            event.occurredAt(),
            requestId()));
  }

  // 요청을 처리하는 스레드에만 있다. 배치·워커에서는 null이다.
  private static String requestId() {
    return MDC.get(RequestTraceIdFilter.TRACE_ID_MDC_KEY);
  }
}
