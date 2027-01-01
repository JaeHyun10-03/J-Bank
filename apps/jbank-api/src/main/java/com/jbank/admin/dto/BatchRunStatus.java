package com.jbank.admin.dto;

/** 운영자에게 보여주는 배치 실행의 결과. Spring Batch의 상태만으로는 구분되지 않는 경우를 나눈다. */
public enum BatchRunStatus {
  /** 실행 중. */
  RUNNING,
  /** 시작한 지 30분이 넘었는데 끝나지 않았다. 중단됐을 수 있다. */
  STALLED,
  SUCCEEDED,
  /** 성공으로 끝났지만 할 일을 건너뛰어 아무것도 검사하지 않았다. */
  NOT_CHECKED,
  FAILED,
  /** 도중에 서버가 꺼져 다음 부팅 때 정리됐다. */
  ABANDONED;

  public boolean isFailure() {
    return this == FAILED || this == ABANDONED;
  }
}
