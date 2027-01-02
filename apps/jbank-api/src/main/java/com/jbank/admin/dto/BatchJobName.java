package com.jbank.admin.dto;

import java.util.Arrays;

/** 운영에서 매일 도는 배치 잡. */
public enum BatchJobName {
  INTEREST_MATURITY("interestMaturityJob"),
  DAILY_CLOSING("dailyClosingJob"),
  LEDGER_RECONCILIATION("ledgerReconciliationJob"),
  CTR_DETECTION("ctrDetectionJob"),
  FDS_DETECTION("fdsDetectionJob");

  private final String jobName;

  BatchJobName(String jobName) {
    this.jobName = jobName;
  }

  /** Spring Batch에 등록된 이름. */
  public String jobName() {
    return jobName;
  }

  public static BatchJobName of(String jobName) {
    return Arrays.stream(values())
        .filter(job -> job.jobName.equals(jobName))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("모르는 배치 잡"));
  }
}
