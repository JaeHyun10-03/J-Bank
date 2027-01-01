package com.jbank.account.service;

import com.jbank.account.domain.AccountReleaseRequest;
import com.jbank.account.domain.ReleaseRequestStatus;
import com.jbank.account.repository.AccountReleaseRequestRepository;
import com.jbank.common.event.AuditEvent;
import java.util.Map;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 더는 승인할 수 없게 된 해제 요청을 시스템이 닫는다. 계좌를 잠근 트랜잭션 안에서만 부른다. */
@Component
public class PendingReleaseCloser {

  private final AccountReleaseRequestRepository releaseRequestRepository;
  private final ApplicationEventPublisher eventPublisher;

  public PendingReleaseCloser(
      AccountReleaseRequestRepository releaseRequestRepository,
      ApplicationEventPublisher eventPublisher) {
    this.releaseRequestRepository = releaseRequestRepository;
    this.eventPublisher = eventPublisher;
  }

  /** 계좌 상태가 바뀌면 앞 상태를 보고 낸 요청은 근거를 잃는다. 남겨 두면 나중에 승인돼 바뀐 상태를 덮는다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void closeByAccountChange(Long accountId) {
    releaseRequestRepository
        .findByAccountIdAndStatus(accountId, ReleaseRequestStatus.PENDING)
        .ifPresent(request -> close(request, "계좌 상태가 바뀌어 닫혔습니다"));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void close(AccountReleaseRequest request, String cause) {
    request.decide(ReleaseRequestStatus.CANCELLED, null, cause);
    eventPublisher.publishEvent(
        AuditEvent.bySystem(
            "RELEASE_CANCELLED",
            "ACCOUNT",
            request.getAccountId(),
            Map.of("releaseRequestId", request.getReleaseRequestId().toString(), "reason", cause)));
  }
}
