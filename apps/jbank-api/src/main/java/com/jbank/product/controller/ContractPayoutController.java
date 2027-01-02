package com.jbank.product.controller;

import com.jbank.auth.config.CurrentCustomerId;
import com.jbank.global.response.ApiResponse;
import com.jbank.product.dto.ContractPayoutResponse;
import com.jbank.product.dto.ContractTerminationRequest;
import com.jbank.product.dto.TerminationQuoteResponse;
import com.jbank.product.dto.UnpaidPayoutRequest;
import com.jbank.product.service.ContractPayoutService;
import com.jbank.transfer.controller.IdempotencyKeyFormat;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "상품", description = "예적금 상품 목록·가입 API")
@RestController
@RequestMapping("/api/v1/contracts/{contractNumber}")
public class ContractPayoutController {

  private final ContractPayoutService payoutService;

  public ContractPayoutController(ContractPayoutService payoutService) {
    this.payoutService = payoutService;
  }

  @Operation(
      summary = "중도해지 예상 조회",
      description =
          """
          지금 해지하면 받을 금액과 만기까지 두면 받을 금액을 줍니다. 아무것도 바꾸지 않습니다.
          해지할 수 없는 계약이면 해지를 요청했을 때와 같은 오류를 돌려줍니다. 없는 계약과 남의 계약은 404입니다.
          """)
  @GetMapping("/termination")
  public ResponseEntity<ApiResponse<TerminationQuoteResponse>> quoteTermination(
      @PathVariable Long contractNumber, @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(payoutService.quoteTermination(contractNumber, customerId)));
  }

  @Operation(
      summary = "중도해지",
      description =
          """
          원금과 세금을 뗀 이자를 가입 계좌에 넣고 계약을 끝냅니다. 예상 조회의 totalAmount를 함께 보냅니다.
          - 이미 끝난 계약 PRD_003, 만기일이 된 계약 PRD_004, 가입금 확인이 필요한 계약 PRD_005
          - 그사이 날짜가 바뀌어 금액이 달라졌으면 PRD_006이고 해지하지 않습니다. 다시 조회해 새 금액을 확인합니다.
          - 가입 계좌가 정상이 아니면 ACC_009입니다.

          같은 Idempotency-Key와 같은 내용으로 다시 보내면 처음 결과를 돌려줍니다. 내용이 다르면 409입니다.
          """)
  @PostMapping("/termination")
  public ResponseEntity<ApiResponse<ContractPayoutResponse>> terminate(
      @PathVariable Long contractNumber,
      @Parameter(description = "클라이언트가 생성한 UUID")
          @RequestHeader("Idempotency-Key")
          @Pattern(regexp = IdempotencyKeyFormat.PATTERN, message = IdempotencyKeyFormat.MESSAGE)
          String idempotencyKey,
      @Valid @RequestBody ContractTerminationRequest request,
      @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            payoutService.terminate(
                contractNumber, request.expectedTotalAmount(), idempotencyKey, customerId)));
  }

  @Operation(
      summary = "받지 못한 만기 금액 받기",
      description =
          """
          가입 계좌가 해지됐거나 예전 만기 처리에서 빠져 받지 못한 돈을 본인의 다른 계좌로 받습니다.
          - 받지 못한 돈이 없는 계약 PRD_007, 가입금 확인이 필요한 계약 PRD_005
          - 받을 계좌가 정상이 아니면 ACC_009, 없는 계좌와 남의 계좌는 404입니다.
          - 이자를 예전에 지급한 계약이면 원금만 주고, 이자에 관한 값은 null입니다.

          같은 Idempotency-Key와 같은 내용으로 다시 보내면 처음 결과를 돌려줍니다. 내용이 다르면 409입니다.
          """)
  @PostMapping("/unpaid-payout")
  public ResponseEntity<ApiResponse<ContractPayoutResponse>> receiveUnpaid(
      @PathVariable Long contractNumber,
      @Parameter(description = "클라이언트가 생성한 UUID")
          @RequestHeader("Idempotency-Key")
          @Pattern(regexp = IdempotencyKeyFormat.PATTERN, message = IdempotencyKeyFormat.MESSAGE)
          String idempotencyKey,
      @Valid @RequestBody UnpaidPayoutRequest request,
      @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            payoutService.receiveUnpaid(
                contractNumber, request.accountNumber(), idempotencyKey, customerId)));
  }
}
