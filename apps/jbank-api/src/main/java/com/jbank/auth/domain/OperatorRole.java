package com.jbank.auth.domain;

/** 운영자가 할 수 있는 일의 범위. 경로별 허용표는 OperatorSecurityConfig에 있다. */
public enum OperatorRole {
  /** 조회만 한다. */
  VIEWER,
  /** 조회에 더해 계좌 정지·해제, 이상거래 처리를 한다. */
  PROCESSOR,
  /** 처리에 더해 운영자 계정을 관리한다. */
  ADMIN,
  /** 비밀번호 없이 들어오는 체험 계정. 개인정보를 가린 조회만 한다. */
  DEMO
}
