package com.jbank.customer.domain;

import com.jbank.global.exception.ErrorCode;

/** 휴대폰번호 표기를 하나로 맞춘다. 표기만 바꿔 발송 제한을 피하거나, 인증한 번호와 가입 번호가 다르게 비교되는 것을 막는다. */
public final class PhoneNumber {

  private static final String FORMAT = "01[0-9]{8,9}";

  private PhoneNumber() {}

  /** 숫자만 남긴 번호. 휴대폰번호가 아니면 400으로 거절한다. */
  public static String normalize(String input) {
    String digits = input.replaceAll("[^0-9]", "");
    if (!digits.matches(FORMAT)) {
      throw new CustomerException(ErrorCode.COMMON_001_VALIDATION_FAILED, "휴대폰번호 형식이 올바르지 않습니다");
    }
    return digits;
  }
}
