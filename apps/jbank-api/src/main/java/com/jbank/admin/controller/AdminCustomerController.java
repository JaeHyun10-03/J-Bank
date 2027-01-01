package com.jbank.admin.controller;

import com.jbank.admin.dto.AdminAccountDetail;
import com.jbank.admin.dto.AdminCustomerDetail;
import com.jbank.admin.dto.AdminCustomerSearchRequest;
import com.jbank.admin.dto.AdminCustomerSummary;
import com.jbank.admin.dto.AdminTransaction;
import com.jbank.admin.service.AdminCustomerService;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.paging.CursorPage;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "운영자 고객 조회", description = "운영자용 고객·계좌·거래 조회 API. 조회할 때마다 감사로그에 남습니다.")
@RestController
@RequestMapping("/api/v1/admin")
public class AdminCustomerController {

  private final AdminCustomerService adminCustomerService;

  public AdminCustomerController(AdminCustomerService adminCustomerService) {
    this.adminCustomerService = adminCustomerService;
  }

  @Operation(
      summary = "고객 검색",
      description =
          """
          고객번호·로그인ID·계좌번호는 정확히, 이름은 앞부분(2자 이상)이 일치하는 고객을 최근 가입순으로 줍니다.
          검색어를 비우면 전체입니다. 검색어가 주소에 남지 않도록 POST로 받습니다. 전화번호로는 찾을 수 없습니다.
          """)
  @PostMapping("/customers/search")
  public ResponseEntity<ApiResponse<CursorPage<AdminCustomerSummary>>> searchCustomers(
      @Valid @RequestBody AdminCustomerSearchRequest request,
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(ApiResponse.success(adminCustomerService.search(request, viewer)));
  }

  @Operation(summary = "고객 상세", description = "연락처·주소·등급 이력·계좌 목록을 줍니다. 주민등록번호는 주지 않습니다.")
  @GetMapping("/customers/{customerId}")
  public ResponseEntity<ApiResponse<AdminCustomerDetail>> getCustomer(
      @PathVariable Long customerId, @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(adminCustomerService.getCustomer(customerId, viewer)));
  }

  @Operation(summary = "계좌 상세(운영자)")
  @GetMapping("/accounts/{accountId}")
  public ResponseEntity<ApiResponse<AdminAccountDetail>> getAdminAccount(
      @PathVariable Long accountId, @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(adminCustomerService.getAccount(accountId, viewer)));
  }

  @Operation(
      summary = "계좌의 거래내역(운영자)",
      description = "인증 대기·취소와 반영 전 입금까지 최신순으로 줍니다. 다음 쪽은 nextCursor를 cursor에 넣어 받습니다.")
  @GetMapping("/accounts/{accountId}/transactions")
  public ResponseEntity<ApiResponse<CursorPage<AdminTransaction>>> getAdminTransactions(
      @PathVariable Long accountId,
      @RequestParam(required = false) String cursor,
      @RequestParam(defaultValue = "20") @Min(1) @Max(CursorPage.MAX_SIZE) int size,
      @Parameter(hidden = true) OperatorViewer viewer) {
    return ResponseEntity.ok(
        ApiResponse.success(adminCustomerService.getTransactions(accountId, cursor, size, viewer)));
  }
}
