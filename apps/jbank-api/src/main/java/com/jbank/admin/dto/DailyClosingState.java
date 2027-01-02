package com.jbank.admin.dto;

/** 일마감이 어디까지 됐는가. */
public enum DailyClosingState {
  /** 어제까지 마감했다. */
  OK,
  /** 어제까지 중 마감하지 않은 날이 있다. */
  BEHIND,
  /** 어긋난 거래 때문에 더 나아가지 못한다. */
  BLOCKED
}
