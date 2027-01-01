package com.jbank.admin.controller;

import com.jbank.admin.service.AdminAuditLogService;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import com.jbank.support.audit.domain.ActorType;
import com.jbank.support.audit.dto.AuditLogResponse;
import com.jbank.support.audit.dto.AuditLogSearch;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.OffsetDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "감사 로그", description = "운영자용 감사 로그 조회 API")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAuditLogController {

  private final AdminAuditLogService adminAuditLogService;

  public AdminAuditLogController(AdminAuditLogService adminAuditLogService) {
    this.adminAuditLogService = adminAuditLogService;
  }

  @Operation(
      summary = "감사 로그 조회",
      description =
          """
          최신순입니다. 조건은 모두 선택이며 함께 쓰면 모두 만족하는 것만 줍니다. 기간을 생략하면 최근 7일이고,
          92일을 넘거나 시작이 끝보다 늦으면 400입니다. requestId는 응답 헤더 X-Request-Id와 같은 값입니다.
          다음 쪽은 응답의 nextCursor를 cursor에 넣어 받습니다. 운영자 로그인이 필요합니다.
          """)
  @GetMapping("/audit-logs")
  public ResponseEntity<ApiResponse<CursorPage<AuditLogResponse>>> getAuditLogs(
      @RequestParam(required = false) String eventType,
      @RequestParam(required = false) ActorType actorType,
      @RequestParam(required = false) String actorId,
      @RequestParam(required = false) String targetType,
      @RequestParam(required = false) String targetId,
      @RequestParam(required = false) String requestId,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          OffsetDateTime from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
          OffsetDateTime to,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size,
      @Parameter(hidden = true) OperatorViewer viewer) {
    AuditLogSearch search =
        new AuditLogSearch(
            eventType, actorType, actorId, targetType, targetId, requestId, from, to);
    return ResponseEntity.ok(
        ApiResponse.success(adminAuditLogService.search(search, cursor, size, viewer)));
  }
}
