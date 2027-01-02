package com.jbank.product.domain;

/** 중도해지 금리표의 버전. 계약에 저장하므로 나중에 표를 바꿔도 이미 가입한 계약은 가입할 때의 표를 쓴다. 저장된 값의 이름은 바꾸지 않는다. */
public enum EarlyTerminationRule {
  V1
}
