package com.jbank.customer.controller;

import com.jbank.customer.dto.PhoneVerificationConfirmRequest;
import com.jbank.customer.dto.PhoneVerificationRequest;
import com.jbank.customer.dto.PhoneVerificationResponse;
import com.jbank.customer.service.PhoneVerificationService;
import com.jbank.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "고객", description = "고객 등록(CDD)과 강화된 고객확인(EDD) API")
@RestController
@RequestMapping("/api/v1/customers/phone-verifications")
public class PhoneVerificationController {

  private final PhoneVerificationService phoneVerificationService;

  public PhoneVerificationController(PhoneVerificationService phoneVerificationService) {
    this.phoneVerificationService = phoneVerificationService;
  }

  @Operation(
      summary = "가입 휴대폰 인증번호 발급",
      description =
          """
          인증이 필요 없습니다. 인증번호는 3분 동안 유효하고, 다시 받으면 이전 번호는 쓸 수 없습니다.
          30초 안에 다시 요청하거나 같은 번호로 1시간에 5번을 넘기면 429가 납니다.
          실제 문자는 보내지 않습니다. 데모 설정을 켠 환경에서만 응답에 번호가 있습니다.
          """)
  @PostMapping
  public ResponseEntity<ApiResponse<PhoneVerificationResponse>> issue(
      @Valid @RequestBody PhoneVerificationRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(ApiResponse.success(phoneVerificationService.issue(request.phone())));
  }

  @Operation(
      summary = "가입 휴대폰 인증번호 확인",
      description =
          """
          맞으면 10분 안에 같은 휴대폰번호로 가입할 수 있습니다. 틀리면 AUTH_004이고 다시 입력할 수 있습니다.
          5번째로 틀리거나 만료되면 AUTH_006이고 인증번호를 다시 받아야 합니다.
          """)
  @PostMapping("/{verificationId}/confirm")
  public ResponseEntity<ApiResponse<Void>> confirm(
      @PathVariable UUID verificationId,
      @Valid @RequestBody PhoneVerificationConfirmRequest request) {
    phoneVerificationService.confirm(verificationId, request.otpCode());
    return ResponseEntity.ok(ApiResponse.success(null));
  }
}
