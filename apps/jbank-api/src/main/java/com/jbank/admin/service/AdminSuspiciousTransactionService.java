package com.jbank.admin.service;

import com.jbank.account.domain.Account;
import com.jbank.account.repository.AccountRepository;
import com.jbank.admin.dto.AdminSuspiciousTransaction;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.CursorPage;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import com.jbank.support.fds.domain.SuspiciousTransaction;
import com.jbank.support.fds.dto.SuspiciousTransactionSearch;
import com.jbank.support.fds.repository.SuspiciousTransactionRepository;
import com.jbank.support.fds.service.SuspiciousTransactionService;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 운영자의 이상거래 조회와 처리. 의심으로 확정해도 계좌를 자동으로 정지하지 않는다. */
@Service
public class AdminSuspiciousTransactionService {

  private final SuspiciousTransactionService suspiciousTransactionService;
  private final SuspiciousTransactionRepository suspiciousTransactionRepository;
  private final AccountRepository accountRepository;
  private final OperatorRepository operatorRepository;
  private final PersonalDataAccess personalDataAccess;
  private final ApplicationEventPublisher eventPublisher;

  public AdminSuspiciousTransactionService(
      SuspiciousTransactionService suspiciousTransactionService,
      SuspiciousTransactionRepository suspiciousTransactionRepository,
      AccountRepository accountRepository,
      OperatorRepository operatorRepository,
      PersonalDataAccess personalDataAccess,
      ApplicationEventPublisher eventPublisher) {
    this.suspiciousTransactionService = suspiciousTransactionService;
    this.suspiciousTransactionRepository = suspiciousTransactionRepository;
    this.accountRepository = accountRepository;
    this.operatorRepository = operatorRepository;
    this.personalDataAccess = personalDataAccess;
    this.eventPublisher = eventPublisher;
  }

  // 조회와 열람 기록을 한 트랜잭션으로 묶는다. 기록하지 못하면 자료도 나가지 않는다.
  @Transactional
  public CursorPage<AdminSuspiciousTransaction> search(
      SuspiciousTransactionSearch search, String cursor, int size, OperatorViewer viewer) {
    CursorPage<SuspiciousTransaction> page =
        suspiciousTransactionService.search(search, cursor, size);
    return personalDataAccess.list(
        viewer,
        "SUSPICIOUS_TRANSACTIONS",
        new CursorPage<>(toResponses(page.content()), page.nextCursor()),
        DemoView::suspiciousTransaction);
  }

  /** 미확인 건을 맡는다. 행을 잠그고 확인하므로 동시에 눌러도 한 명만 담당자가 된다. */
  @Transactional
  public AdminSuspiciousTransaction assign(Long suspiciousTransactionId, Long operatorId) {
    SuspiciousTransaction row = lock(suspiciousTransactionId);
    if (row.getCaseStatus() != SuspiciousCaseStatus.OPEN) {
      throw conflict("이미 다른 운영자가 맡았거나 처리된 건입니다");
    }
    row.assign(operatorId);
    record(row, SuspiciousCaseStatus.OPEN, operatorId);
    return toResponses(List.of(row)).getFirst();
  }

  /** 담당자가 결론을 낸다. 담당자가 자리를 비울 수 있어 관리자도 할 수 있다. */
  @Transactional
  public AdminSuspiciousTransaction conclude(
      Long suspiciousTransactionId, SuspiciousCaseStatus result, String memo, Long operatorId) {
    if (!result.isConclusion()) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "결론은 CLEARED 또는 CONFIRMED여야 합니다");
    }
    SuspiciousTransaction row = lock(suspiciousTransactionId);
    if (row.getCaseStatus() != SuspiciousCaseStatus.INVESTIGATING) {
      throw conflict("확인 중인 건만 결론을 낼 수 있습니다");
    }
    if (!operatorId.equals(row.getAssignedTo()) && !isAdmin(operatorId)) {
      throw new DomainException(ErrorCode.COMMON_003_FORBIDDEN, "담당자나 관리자만 결론을 낼 수 있습니다");
    }
    row.conclude(result, memo.strip(), operatorId);
    record(row, SuspiciousCaseStatus.INVESTIGATING, operatorId);
    return toResponses(List.of(row)).getFirst();
  }

  private SuspiciousTransaction lock(Long suspiciousTransactionId) {
    return suspiciousTransactionRepository
        .findByIdForUpdate(suspiciousTransactionId)
        .orElseThrow(() -> new DomainException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  private boolean isAdmin(Long operatorId) {
    return operatorRepository
        .findById(operatorId)
        .filter(operator -> operator.getRole() == OperatorRole.ADMIN)
        .isPresent();
  }

  // 메모에는 고객 정보가 섞일 수 있어 감사로그에는 상태만 남긴다. 메모는 이상거래 행에 있다.
  private void record(SuspiciousTransaction row, SuspiciousCaseStatus previous, Long operatorId) {
    eventPublisher.publishEvent(
        AuditEvent.byOperator(
            operatorId,
            "SUSPICIOUS_CASE_CHANGED",
            "SUSPICIOUS_TRANSACTION",
            row.getSuspiciousTransactionId(),
            Map.of("previousStatus", previous.name(), "newStatus", row.getCaseStatus().name())));
  }

  // 행마다 조회하지 않도록 한 쪽 분량의 계좌번호와 운영자 아이디를 한 번에 읽는다.
  private List<AdminSuspiciousTransaction> toResponses(List<SuspiciousTransaction> rows) {
    Set<Long> accountIds =
        rows.stream().map(SuspiciousTransaction::getAccountId).collect(Collectors.toSet());
    Set<Long> operatorIds =
        rows.stream()
            .flatMap(row -> Stream.of(row.getAssignedTo(), row.getConcludedBy()))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<Long, String> accountNumbers =
        accountRepository.findAllById(accountIds).stream()
            .collect(Collectors.toMap(Account::getAccountId, Account::getAccountNumber));
    Map<Long, String> loginIds =
        operatorRepository.findAllById(operatorIds).stream()
            .collect(Collectors.toMap(Operator::getOperatorId, Operator::getLoginId));
    return rows.stream()
        .map(row -> AdminSuspiciousTransaction.of(row, accountNumbers, loginIds))
        .toList();
  }

  private static DomainException conflict(String message) {
    return new DomainException(ErrorCode.COMMON_005_CONFLICT, message);
  }
}
