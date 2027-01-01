package com.jbank.admin.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountReleaseRequest;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.ReleaseRequestStatus;
import com.jbank.account.repository.AccountReleaseRequestRepository;
import com.jbank.account.repository.AccountRepository;
import com.jbank.account.service.PendingReleaseCloser;
import com.jbank.admin.dto.AdminReleaseRequest;
import com.jbank.admin.repository.AdminReleaseRequestRepository;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.common.event.AccountStatusChangedEvent;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 정지·휴면 계좌의 해제 요청과 승인.
 *
 * <p>어느 동작이든 계좌를 FOR UPDATE로 먼저 잠그고 요청을 잠근다. 정지·휴면·해지도 계좌부터 잠그므로 같은 계좌의 일은 한 줄로 처리되고, 뒤에 온 쪽은 앞의
 * 결과를 보고 판단한다.
 */
@Service
public class AdminAccountReleaseService {

  private final AccountRepository accountRepository;
  private final AccountReleaseRequestRepository releaseRequestRepository;
  private final AdminReleaseRequestRepository adminReleaseRequestRepository;
  private final OperatorRepository operatorRepository;
  private final PendingReleaseCloser pendingReleaseCloser;
  private final PersonalDataAccess personalDataAccess;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;

  public AdminAccountReleaseService(
      AccountRepository accountRepository,
      AccountReleaseRequestRepository releaseRequestRepository,
      AdminReleaseRequestRepository adminReleaseRequestRepository,
      OperatorRepository operatorRepository,
      PendingReleaseCloser pendingReleaseCloser,
      PersonalDataAccess personalDataAccess,
      ApplicationEventPublisher eventPublisher,
      TransactionTemplate transactionTemplate) {
    this.accountRepository = accountRepository;
    this.releaseRequestRepository = releaseRequestRepository;
    this.adminReleaseRequestRepository = adminReleaseRequestRepository;
    this.operatorRepository = operatorRepository;
    this.pendingReleaseCloser = pendingReleaseCloser;
    this.personalDataAccess = personalDataAccess;
    this.eventPublisher = eventPublisher;
    this.transactionTemplate = transactionTemplate;
  }

  @Transactional
  public CursorPage<AdminReleaseRequest> list(
      ReleaseRequestStatus status, String encodedCursor, int size, OperatorViewer viewer) {
    Cursor cursor = Cursor.parseId(encodedCursor);
    Long before = cursor == null ? Long.MAX_VALUE : cursor.id();
    Limit limit = Limit.of(size + 1);
    List<AdminReleaseRequest> rows =
        status == null
            ? adminReleaseRequestRepository.findNewest(before, limit)
            : adminReleaseRequestRepository.findNewestByStatus(status, before, limit);
    CursorPage<AdminReleaseRequest> page =
        CursorPage.of(
            rows,
            size,
            row -> Cursor.of(Long.parseLong(row.releaseRequestId())),
            Function.identity());
    return personalDataAccess.list(viewer, "RELEASE_REQUESTS", page, DemoView::releaseRequest);
  }

  @Transactional
  public AdminReleaseRequest request(Long accountId, String reason, Long operatorId) {
    Account account = accountRepository.lockForStatusChange(accountId).orElseThrow(this::notFound);
    if (!isReleasable(account)) {
      throw new DomainException(ErrorCode.ACC_007_INVALID_STATUS_TRANSITION);
    }
    if (releaseRequestRepository.existsByAccountIdAndStatus(
        accountId, ReleaseRequestStatus.PENDING)) {
      throw conflict("이미 승인을 기다리는 해제 요청이 있습니다");
    }
    AccountReleaseRequest saved =
        releaseRequestRepository.save(
            new AccountReleaseRequest(accountId, reason.strip(), operatorId));
    record("RELEASE_REQUESTED", saved, operatorId, saved.getReason());
    return adminReleaseRequestRepository.get(saved.getReleaseRequestId());
  }

  /**
   * 승인하면 계좌가 정상이 된다. 승인할 수 없게 된 요청이면 닫은 뒤 409를 준다. 예외를 트랜잭션 안에서 던지면 닫은 사실까지 되돌려지므로, 커밋한 다음에 던진다.
   */
  public AdminReleaseRequest approve(Long releaseRequestId, Long operatorId) {
    String closedBecause =
        transactionTemplate.execute(
            status -> {
              Locked locked = lock(releaseRequestId);
              AccountReleaseRequest request = locked.request();
              if (request.getRequestedBy().equals(operatorId)) {
                throw new DomainException(ErrorCode.ACC_016_SELF_APPROVAL_NOT_ALLOWED);
              }
              if (!canStillRequest(request.getRequestedBy())) {
                return close(request, "요청한 운영자에게 더는 처리 권한이 없어 닫혔습니다");
              }
              if (!isReleasable(locked.account())) {
                return close(request, "계좌 상태가 바뀌어 닫혔습니다");
              }
              release(locked.account(), request, operatorId);
              return null;
            });
    if (closedBecause != null) {
      throw conflict("해제 요청을 승인할 수 없습니다. " + closedBecause);
    }
    return adminReleaseRequestRepository.get(releaseRequestId);
  }

  private void release(Account account, AccountReleaseRequest request, Long operatorId) {
    AccountStatus previous = account.getStatus();
    request.decide(ReleaseRequestStatus.APPROVED, operatorId, null);
    account.changeStatus(AccountStatus.ACTIVE);
    eventPublisher.publishEvent(
        new AccountStatusChangedEvent(
            account.getAccountId(),
            previous.name(),
            AccountStatus.ACTIVE.name(),
            "OPERATOR",
            operatorId.toString(),
            Map.of(
                "releaseRequestId", request.getReleaseRequestId().toString(),
                "requestedBy", request.getRequestedBy().toString()),
            OffsetDateTime.now()));
  }

  @Transactional
  public AdminReleaseRequest reject(Long releaseRequestId, String reason, Long operatorId) {
    AccountReleaseRequest request = lock(releaseRequestId).request();
    request.decide(ReleaseRequestStatus.REJECTED, operatorId, reason.strip());
    record("RELEASE_REJECTED", request, operatorId, request.getDecisionReason());
    return flushAndGet(releaseRequestId);
  }

  @Transactional
  public AdminReleaseRequest cancel(Long releaseRequestId, Long operatorId) {
    AccountReleaseRequest request = lock(releaseRequestId).request();
    if (!request.getRequestedBy().equals(operatorId)) {
      throw new DomainException(ErrorCode.COMMON_003_FORBIDDEN, "요청한 운영자만 취소할 수 있습니다");
    }
    request.decide(ReleaseRequestStatus.CANCELLED, operatorId, null);
    record("RELEASE_CANCELLED", request, operatorId, null);
    return flushAndGet(releaseRequestId);
  }

  /** 계좌 → 요청 순서로 잠근 대기 중인 요청. */
  private record Locked(Account account, AccountReleaseRequest request) {}

  private Locked lock(Long releaseRequestId) {
    Long accountId =
        releaseRequestRepository.findAccountId(releaseRequestId).orElseThrow(this::notFound);
    Account account = accountRepository.lockForStatusChange(accountId).orElseThrow(this::notFound);
    AccountReleaseRequest request =
        releaseRequestRepository.findByIdForUpdate(releaseRequestId).orElseThrow(this::notFound);
    if (!request.isPending()) {
      throw conflict("이미 처리된 해제 요청입니다");
    }
    return new Locked(account, request);
  }

  private String close(AccountReleaseRequest request, String cause) {
    pendingReleaseCloser.close(request, cause);
    return cause;
  }

  private boolean canStillRequest(Long requesterId) {
    return operatorRepository
        .findById(requesterId)
        .filter(requester -> requester.getStatus() == OperatorStatus.ACTIVE)
        .filter(
            requester ->
                requester.getRole() == OperatorRole.PROCESSOR
                    || requester.getRole() == OperatorRole.ADMIN)
        .isPresent();
  }

  private static boolean isReleasable(Account account) {
    return account.getStatus() == AccountStatus.SUSPENDED
        || account.getStatus() == AccountStatus.DORMANT;
  }

  private AdminReleaseRequest flushAndGet(Long releaseRequestId) {
    releaseRequestRepository.flush();
    return adminReleaseRequestRepository.get(releaseRequestId);
  }

  private void record(
      String eventType, AccountReleaseRequest request, Long operatorId, String reason) {
    String id = request.getReleaseRequestId().toString();
    eventPublisher.publishEvent(
        AuditEvent.byOperator(
            operatorId,
            eventType,
            "ACCOUNT",
            request.getAccountId(),
            reason == null
                ? Map.of("releaseRequestId", id)
                : Map.of("releaseRequestId", id, "reason", reason)));
  }

  private DomainException notFound() {
    return new DomainException(ErrorCode.COMMON_004_NOT_FOUND);
  }

  private static DomainException conflict(String message) {
    return new DomainException(ErrorCode.COMMON_005_CONFLICT, message);
  }
}
