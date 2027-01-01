package com.jbank.admin.dto;

/** 마지막 원장 대사의 상태. 검사한 적이 없는 것을 정상으로 보이게 하지 않는다. */
public enum ReconciliationState {
  NO_RECORD,
  OK,
  PROBLEM
}
