package com.jbank.global.exception;

import org.springframework.http.HttpStatus;

public enum ErrorCode {
  COMMON_001_VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "요청 필드 형식 또는 필수값 검증 실패"),
  COMMON_002_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증 쿠키 누락 또는 만료"),
  COMMON_003_FORBIDDEN(HttpStatus.FORBIDDEN, "인증은 되었으나 해당 자원에 대한 권한 없음"),
  COMMON_004_NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 자원이 존재하지 않음"),
  COMMON_005_CONFLICT(HttpStatus.CONFLICT, "상태 충돌(중복 요청, 동시성 충돌 등)"),
  COMMON_006_INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류"),
  COMMON_007_CSRF_TOKEN_INVALID(HttpStatus.FORBIDDEN, "위조 방지 토큰 누락 또는 쿠키 값과 헤더 값 불일치"),
  COMMON_008_METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 HTTP 메서드"),
  COMMON_009_UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 Content-Type"),
  COMMON_010_TOO_MANY_REQUESTS(HttpStatus.TOO_MANY_REQUESTS, "요청이 너무 많습니다. 잠시 뒤 다시 시도해주세요"),
  COMMON_011_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "지금은 처리할 수 없습니다. 잠시 뒤 다시 시도해주세요"),

  ACC_001_DUPLICATE_RESIDENT_REG_NO(HttpStatus.CONFLICT, "이미 등록된 실명번호입니다"),
  ACC_003_EDD_EVIDENCE_INSUFFICIENT(
      HttpStatus.UNPROCESSABLE_ENTITY, "소명 자료가 불충분하여 위험도를 재평가할 수 없습니다"),
  ACC_004_CUSTOMER_NOT_HIGH_RISK(HttpStatus.CONFLICT, "고위험으로 분류되지 않은 고객입니다"),
  ACC_005_CDD_NOT_COMPLETED(HttpStatus.FORBIDDEN, "고객확인(CDD)이 완료되지 않았습니다"),
  ACC_006_CUSTOMER_STATUS_INVALID(HttpStatus.CONFLICT, "정지 또는 해지 상태의 고객입니다"),
  ACC_007_INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "허용되지 않는 계좌 상태 전이입니다"),
  ACC_008_BALANCE_NOT_ZERO(HttpStatus.CONFLICT, "잔액이 0원이 아닌 계좌는 해지할 수 없습니다"),
  ACC_009_ACCOUNT_STATUS_INVALID(HttpStatus.CONFLICT, "정지 또는 해지된 계좌입니다"),
  ACC_010_HOLD_AMOUNT_REMAINS(HttpStatus.CONFLICT, "지급정지 금액이 남아있어 해지할 수 없습니다"),
  ACC_011_DUPLICATE_LOGIN_ID(HttpStatus.CONFLICT, "이미 사용 중인 로그인ID입니다"),
  ACC_012_PENDING_CREDIT_EXISTS(HttpStatus.CONFLICT, "처리 중인 입금이 있어 해지할 수 없습니다"),
  ACC_013_ACTIVE_CONTRACT_EXISTS(
      HttpStatus.CONFLICT,
      "가입 중인 상품이 있어 해지할 수 없습니다. 상품을 먼저 중도해지하거나 만기 후 다시 시도해주세요. 상품을 해지할 수 없으면 고객센터에 문의해주세요"),
  ACC_014_SCHEDULED_TRANSFER_EXISTS(HttpStatus.CONFLICT, "진행 중인 예약·자동이체가 있어 해지할 수 없습니다. 먼저 취소해주세요"),
  ACC_015_RELEASE_APPROVAL_REQUIRED(HttpStatus.CONFLICT, "정상으로 되돌리려면 해제 요청과 다른 운영자의 승인이 필요합니다"),
  ACC_016_SELF_APPROVAL_NOT_ALLOWED(HttpStatus.FORBIDDEN, "본인이 요청한 해제는 승인할 수 없습니다"),

  TXN_001_INSUFFICIENT_BALANCE(HttpStatus.CONFLICT, "출금 가능 금액을 초과했습니다"),
  TXN_002_SAME_ACCOUNT_TRANSFER(HttpStatus.BAD_REQUEST, "출금계좌와 입금계좌가 동일합니다"),
  TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, "입금계좌 번호가 존재하지 않습니다"),
  TXN_004_COUNTERPARTY_ACCOUNT_INVALID(HttpStatus.CONFLICT, "입금계좌가 정지 또는 해지 상태입니다"),
  TXN_005_TRANSACTION_NOT_PENDING(HttpStatus.CONFLICT, "이미 완료되었거나 만료되어 취소된 거래입니다"),

  AUTH_001_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "로그인ID 또는 비밀번호가 일치하지 않습니다"),
  AUTH_002_ACCOUNT_LOCKED(HttpStatus.LOCKED, "비밀번호 연속 실패로 계정이 잠겼습니다"),
  AUTH_003_REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "갱신 쿠키가 만료, 위조 또는 이미 사용되어 폐기되었습니다"),
  AUTH_004_OTP_MISMATCH(HttpStatus.BAD_REQUEST, "입력한 OTP가 발급된 값과 다릅니다"),
  AUTH_005_OTP_EXPIRED(HttpStatus.GONE, "OTP 유효시간(3분)이 지났습니다"),
  AUTH_006_PHONE_VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "휴대폰 인증을 다시 받아주세요"),
  AUTH_007_PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN, "임시 비밀번호를 먼저 변경해주세요"),
  AUTH_008_CURRENT_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "현재 비밀번호가 일치하지 않습니다"),

  SCH_001_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "진행 중인 예약·자동이체는 20건까지 등록할 수 있습니다"),

  PRD_001_MIN_AMOUNT_NOT_MET(HttpStatus.BAD_REQUEST, "최소 가입금액에 미달합니다"),
  PRD_002_PRODUCT_NOT_AVAILABLE(HttpStatus.CONFLICT, "판매 중지된 상품입니다"),
  PRD_003_CONTRACT_ENDED(HttpStatus.CONFLICT, "이미 끝난 계약입니다"),
  PRD_004_CONTRACT_MATURED(HttpStatus.CONFLICT, "만기일이 된 계약은 중도해지할 수 없습니다. 만기 금액으로 지급됩니다"),
  PRD_005_PAYOUT_ON_HOLD(HttpStatus.CONFLICT, "가입금 확인이 필요해 지급할 수 없습니다. 고객센터에 문의해주세요"),
  PRD_006_PAYOUT_AMOUNT_CHANGED(HttpStatus.CONFLICT, "받을 금액이 바뀌었습니다. 새 금액을 확인해주세요"),
  PRD_007_NO_UNPAID_AMOUNT(HttpStatus.CONFLICT, "받지 못한 돈이 없는 계약입니다");

  private final HttpStatus httpStatus;
  private final String message;

  ErrorCode(HttpStatus httpStatus, String message) {
    this.httpStatus = httpStatus;
    this.message = message;
  }

  public HttpStatus getHttpStatus() {
    return httpStatus;
  }

  public String getMessage() {
    return message;
  }
}
