package com.jbank.admin.controller;

import com.jbank.admin.dto.ServerLogLine;
import com.jbank.admin.dto.ServerLogSearchRequest;
import com.jbank.admin.log.ServerLogService;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "서버 로그", description = "운영자용 서버·배치·DB 로그 검색 API")
@RestController
@RequestMapping("/api/v1/admin/server-logs")
public class ServerLogController {

  private final ServerLogService serverLogService;

  public ServerLogController(ServerLogService serverLogService) {
    this.serverLogService = serverLogService;
  }

  @Operation(
      summary = "서버 로그 검색",
      description =
          """
          최신순입니다. 기간은 최대 24시간이고 로그는 15일 동안 보관합니다. 고객의 값으로 보이는 글자는 가려서 줍니다.
          검색할 때마다 열람을 기록합니다(검색어는 기록하지 않음). 체험 계정은 쓸 수 없습니다.
          동시에 2건까지 검색하며 넘으면 429, 로그 저장소를 쓸 수 없으면 503입니다.
          다음 쪽은 조건을 그대로 두고 응답의 nextCursor를 cursor에 넣어 받습니다.
          """)
  @PostMapping("/search")
  public ResponseEntity<ApiResponse<CursorPage<ServerLogLine>>> searchServerLogs(
      @Valid @RequestBody ServerLogSearchRequest request,
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(ApiResponse.success(serverLogService.search(request, viewer)));
  }
}
