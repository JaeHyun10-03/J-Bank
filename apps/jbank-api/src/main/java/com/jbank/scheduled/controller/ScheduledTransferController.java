package com.jbank.scheduled.controller;

import com.jbank.auth.config.CurrentCustomerId;
import com.jbank.global.response.ApiResponse;
import com.jbank.global.response.PageResponse;
import com.jbank.scheduled.domain.ScheduledTransferStatus;
import com.jbank.scheduled.dto.ScheduledTransferRequest;
import com.jbank.scheduled.dto.ScheduledTransferResponse;
import com.jbank.scheduled.dto.ScheduledTransferRunResponse;
import com.jbank.scheduled.service.ScheduledTransferService;
import com.jbank.transfer.controller.IdempotencyKeyFormat;
import com.jbank.transfer.dto.OtpVerificationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "예약·자동이체", description = "정한 날에 한 번 또는 매달 보내는 이체 API")
@RestController
@RequestMapping("/api/v1/scheduled-transfers")
public class ScheduledTransferController {

  private final ScheduledTransferService scheduledTransferService;

  public ScheduledTransferController(ScheduledTransferService scheduledTransferService) {
    this.scheduledTransferService = scheduledTransferService;
  }

  @Operation(
      summary = "예약·자동이체 등록",
      description =
          """
          예정일 09:00(한국 시간)부터 실행됩니다. 등록할 때 잔액을 확인하거나 묶지 않습니다.
          1천만 원을 넘으면 인증 대기(202)로 만들어지고 3분 안에 인증번호를 확인해야 시작됩니다.
          진행 중인 예약은 고객당 20건까지이고 넘으면 409(SCH_001)가 납니다.
          예금주 조회와 합쳐 10분에 30회를 넘으면 429가 납니다. 같은 Idempotency-Key로 다시 보내면 처음 만든 예약을 돌려줍니다.
          """)
  @PostMapping
  public ResponseEntity<ApiResponse<ScheduledTransferResponse>> register(
      @Parameter(description = "클라이언트가 생성한 UUID")
          @RequestHeader("Idempotency-Key")
          @Pattern(regexp = IdempotencyKeyFormat.PATTERN, message = IdempotencyKeyFormat.MESSAGE)
          String idempotencyKey,
      @Valid @RequestBody ScheduledTransferRequest request,
      @CurrentCustomerId Long customerId) {
    ScheduledTransferResponse response =
        scheduledTransferService.register(request, idempotencyKey, customerId);
    HttpStatus status =
        response.status() == ScheduledTransferStatus.PENDING_OTP
            ? HttpStatus.ACCEPTED
            : HttpStatus.CREATED;
    return ResponseEntity.status(status).body(ApiResponse.success(response));
  }

  @Operation(
      summary = "고액 예약의 인증번호 확인",
      description =
          """
          맞으면 예약이 시작되고 실행할 때는 다시 묻지 않습니다. 틀리면 400(AUTH_004)이고 5번 틀리면 예약이 취소됩니다.
          3분이 지나면 410(AUTH_005), 이미 시작됐거나 취소된 예약이면 409(TXN_005)이고 다시 등록해야 합니다.
          """)
  @PostMapping("/{scheduledTransferId}/otp-verifications")
  public ResponseEntity<ApiResponse<ScheduledTransferResponse>> verifyOtp(
      @PathVariable Long scheduledTransferId,
      @Valid @RequestBody OtpVerificationRequest request,
      @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            scheduledTransferService.verifyOtp(
                scheduledTransferId, request.otpCode(), customerId)));
  }

  @Operation(
      summary = "예약·자동이체 목록",
      description = "내 예약을 최신순으로 줍니다. 인증하지 않고 만료되거나 취소된 예약은 나오지 않습니다.")
  @GetMapping
  public ResponseEntity<ApiResponse<PageResponse<ScheduledTransferResponse>>> list(
      Pageable pageable, @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(scheduledTransferService.list(customerId, pageable)));
  }

  @Operation(summary = "예약·자동이체 상세", description = "남의 예약은 없는 것과 같이 404입니다.")
  @GetMapping("/{scheduledTransferId}")
  public ResponseEntity<ApiResponse<ScheduledTransferResponse>> get(
      @PathVariable Long scheduledTransferId, @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(scheduledTransferService.get(scheduledTransferId, customerId)));
  }

  @Operation(summary = "회차별 실행 결과", description = "예정일의 최신순입니다. 예정일과 실제 실행 시각을 함께 줍니다.")
  @GetMapping("/{scheduledTransferId}/runs")
  public ResponseEntity<ApiResponse<PageResponse<ScheduledTransferRunResponse>>> listRuns(
      @PathVariable Long scheduledTransferId,
      Pageable pageable,
      @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(
            scheduledTransferService.listRuns(scheduledTransferId, customerId, pageable)));
  }

  @Operation(
      summary = "예약·자동이체 취소",
      description =
          """
          앞으로의 회차를 모두 멈춥니다. 이미 실행된 회차는 되돌리지 않습니다. 이미 취소한 예약이면 그대로 성공이고,
          모든 회차가 끝난 예약이면 409(TXN_005)가 납니다.
          """)
  @PostMapping("/{scheduledTransferId}/cancel")
  public ResponseEntity<ApiResponse<ScheduledTransferResponse>> cancel(
      @PathVariable Long scheduledTransferId, @CurrentCustomerId Long customerId) {
    return ResponseEntity.ok(
        ApiResponse.success(scheduledTransferService.cancel(scheduledTransferId, customerId)));
  }
}
