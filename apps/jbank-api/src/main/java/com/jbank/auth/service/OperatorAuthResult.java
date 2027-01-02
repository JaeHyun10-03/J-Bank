package com.jbank.auth.service;

import com.jbank.auth.dto.OperatorLoginResponse;

/** 컨트롤러가 쿠키를 쓰는 데 필요한 토큰 원문까지 담은 내부 전송용 타입. API 응답 바디가 아니다. */
public record OperatorAuthResult(OperatorLoginResponse body, String operatorToken) {

  // 토큰 원문이라 로그나 예외 메시지에 섞여도 드러나지 않게 가린다.
  @Override
  public String toString() {
    return "OperatorAuthResult[body=" + body + ", operatorToken=***]";
  }
}
