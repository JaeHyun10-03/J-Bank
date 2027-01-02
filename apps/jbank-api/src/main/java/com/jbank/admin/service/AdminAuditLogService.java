package com.jbank.admin.service;

import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.CursorPage;
import com.jbank.support.audit.dto.AuditLogResponse;
import com.jbank.support.audit.dto.AuditLogSearch;
import com.jbank.support.audit.service.AuditLogService;
import org.springframework.stereotype.Service;

/** 운영자의 감사로그 조회. 감사로그에는 이름·연락처가 없어 열람을 따로 기록하지 않는다. */
@Service
public class AdminAuditLogService {

  private final AuditLogService auditLogService;

  public AdminAuditLogService(AuditLogService auditLogService) {
    this.auditLogService = auditLogService;
  }

  public CursorPage<AuditLogResponse> search(
      AuditLogSearch search, String cursor, int size, OperatorViewer viewer) {
    // 번호를 넣어 보며 누가 무엇을 했는지 좁혀 갈 수 없게 한다.
    if (viewer.demo() && (search.actorId() != null || search.targetId() != null)) {
      throw new DomainException(ErrorCode.COMMON_003_FORBIDDEN, "체험 계정은 행위자나 대상을 지정해 찾을 수 없습니다");
    }
    CursorPage<AuditLogResponse> page = auditLogService.search(search, cursor, size);
    return viewer.demo() ? page.map(DemoView::auditLog) : page;
  }
}
