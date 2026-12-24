package com.jbank.auth.jwt;

/**
 * 쿠키로 받은 refresh 토큰 원문. Spring MVC는 TRACE에서 컨트롤러 인자를 toString으로 남기므로, String으로 받으면 원문이 로그에 찍힌다. 문자열
 * 하나를 받는 생성자가 있어 Spring이 쿠키 값을 이 타입으로 바로 바꾼다.
 */
public record RefreshToken(String token) {

  @Override
  public String toString() {
    return "RefreshToken[***]";
  }
}
