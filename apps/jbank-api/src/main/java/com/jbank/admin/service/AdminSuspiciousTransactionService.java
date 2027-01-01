package com.jbank.admin.service;

import com.jbank.global.paging.CursorPage;
import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.dto.SuspiciousTransactionResponse;
import com.jbank.support.fds.service.SuspiciousTransactionService;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 운영자의 이상거래 조회. 조회와 열람 기록을 한 트랜잭션으로 묶는다. */
@Service
public class AdminSuspiciousTransactionService {

  private final SuspiciousTransactionService suspiciousTransactionService;
  private final PersonalDataAccess personalDataAccess;

  public AdminSuspiciousTransactionService(
      SuspiciousTransactionService suspiciousTransactionService,
      PersonalDataAccess personalDataAccess) {
    this.suspiciousTransactionService = suspiciousTransactionService;
    this.personalDataAccess = personalDataAccess;
  }

  @Transactional
  public CursorPage<SuspiciousTransactionResponse> search(
      FdsRuleType ruleType,
      OffsetDateTime from,
      OffsetDateTime to,
      String cursor,
      int size,
      Long operatorId) {
    CursorPage<SuspiciousTransactionResponse> page =
        suspiciousTransactionService.search(ruleType, from, to, cursor, size);
    personalDataAccess.recordList(operatorId, "SUSPICIOUS_TRANSACTIONS", page.content().size());
    return page;
  }
}
