package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.global.exception.ErrorCode;
import java.nio.charset.StandardCharsets;

/** 운영자 비밀번호의 길이 규칙. */
final class OperatorPasswordPolicy {

  static final int MIN_LENGTH = 12;

  /** bcrypt는 72바이트까지만 비교에 쓴다. 그보다 긴 비밀번호는 뒷부분이 달라도 같다고 판정될 수 있어 받지 않는다. */
  static final int MAX_BYTES = 72;

  private OperatorPasswordPolicy() {}

  static boolean isTooLong(String password) {
    return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
  }

  static void requireValid(String password) {
    if (password.length() < MIN_LENGTH || isTooLong(password)) {
      throw new AuthException(
          ErrorCode.COMMON_001_VALIDATION_FAILED,
          "비밀번호는 " + MIN_LENGTH + "자 이상, " + MAX_BYTES + "바이트 이하여야 합니다");
    }
  }
}
