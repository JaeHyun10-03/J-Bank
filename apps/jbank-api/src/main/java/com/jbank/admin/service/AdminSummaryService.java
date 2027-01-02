package com.jbank.admin.service;

import com.jbank.account.domain.ReleaseRequestStatus;
import com.jbank.account.repository.AccountReleaseRequestRepository;
import com.jbank.account.repository.AccountRepository;
import com.jbank.admin.dto.AdminSummary;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import com.jbank.support.fds.repository.SuspiciousTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 할 일의 건수와 경고만 준다. 개인정보가 없어 열람 기록을 남기지 않는다. */
@Service
public class AdminSummaryService {

  private final SuspiciousTransactionRepository suspiciousTransactionRepository;
  private final AccountReleaseRequestRepository releaseRequestRepository;
  private final AccountRepository accountRepository;
  private final AdminBatchService adminBatchService;
  private final AdminAccountingService adminAccountingService;

  public AdminSummaryService(
      SuspiciousTransactionRepository suspiciousTransactionRepository,
      AccountReleaseRequestRepository releaseRequestRepository,
      AccountRepository accountRepository,
      AdminBatchService adminBatchService,
      AdminAccountingService adminAccountingService) {
    this.suspiciousTransactionRepository = suspiciousTransactionRepository;
    this.releaseRequestRepository = releaseRequestRepository;
    this.accountRepository = accountRepository;
    this.adminBatchService = adminBatchService;
    this.adminAccountingService = adminAccountingService;
  }

  @Transactional(readOnly = true)
  public AdminSummary summarize() {
    return new AdminSummary(
        suspiciousTransactionRepository.countByCaseStatus(SuspiciousCaseStatus.OPEN),
        releaseRequestRepository.countByStatus(ReleaseRequestStatus.PENDING),
        accountRepository.countSuspended(),
        adminBatchService.countFailedJobs(),
        adminBatchService.lastReconciliationState(),
        adminAccountingService.state());
  }
}
