package com.jbank.admin.dto;

/** 운영자가 볼 수 있는 로그의 종류. 그 밖의 컨테이너(Grafana 등) 로그는 어드민에서 볼 수 없다. */
public enum ServerLogSource {
  /** api 서버가 남긴 로그. 요청 기록은 빼고. */
  SERVER,
  /** HTTP 요청마다 남는 한 줄. */
  REQUEST,
  /** 배치 컨테이너의 로그. */
  BATCH,
  /** PostgreSQL의 로그. */
  DATABASE
}
