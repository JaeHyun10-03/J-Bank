package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminSummary;
import com.jbank.admin.service.AdminSummaryService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 요약", description = "처리할 일의 건수와 경고")
@RestController
@RequestMapping("/api/v1/admin/summary")
public class AdminSummaryController {

  private final AdminSummaryService adminSummaryService;

  public AdminSummaryController(AdminSummaryService adminSummaryService) {
    this.adminSummaryService = adminSummaryService;
  }

  @Operation(
      summary = "요약",
      description = "미확인 이상거래, 승인을 기다리는 해제 요청, 정지 계좌의 수와, 실패한 배치와 마지막 원장 대사의 상태입니다.")
  @GetMapping
  public ResponseEntity<ApiResponse<AdminSummary>> getSummary() {
    return ResponseEntity.ok(ApiResponse.success(adminSummaryService.summarize()));
  }
}
