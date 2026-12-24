package com.jbank.scheduled.service;

import com.jbank.scheduled.domain.RunStatus;
import com.jbank.scheduled.domain.ScheduledTransferDates;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import com.jbank.scheduled.repository.DueRun;
import com.jbank.scheduled.repository.ScheduledTransferRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 기한이 된 회차를 한 건씩 실행한다. 한 건의 실패가 다른 이체를 막지 않는다. */
@Service
public class ScheduledTransferRunner {

  private static final Logger log = LoggerFactory.getLogger(ScheduledTransferRunner.class);
  private static final String METRIC = "jbank.scheduled.transfer.runs";

  private final ScheduledTransferRepository scheduledTransferRepository;
  private final ScheduledTransferExecutor executor;
  private final MeterRegistry meterRegistry;
  private final Clock clock;
  private final Limit batchSize;

  public ScheduledTransferRunner(
      ScheduledTransferRepository scheduledTransferRepository,
      ScheduledTransferExecutor executor,
      MeterRegistry meterRegistry,
      Clock clock,
      @Value("${jbank.scheduled-transfer.worker.batch-size:100}") int batchSize) {
    this.scheduledTransferRepository = scheduledTransferRepository;
    this.executor = executor;
    this.meterRegistry = meterRegistry;
    this.clock = clock;
    this.batchSize = Limit.of(batchSize);
    // 한 번도 실패하지 않아도 지표가 보여야 '실패 없음'과 '수집 안 됨'을 구분할 수 있다.
    for (RunStatus status :
        new RunStatus[] {RunStatus.SUCCEEDED, RunStatus.RETRYING, RunStatus.FAILED}) {
      count(status, 0);
    }
  }

  /** 밀린 회차가 여러 달이면 부를 때마다 예약당 한 회차씩 실행한다. */
  public void runDue() {
    Instant now = clock.instant();
    // 밀린 회차도 09시 전에는 실행하지 않는다. 고객에게 안내한 실행 시각이다.
    if (now.atZone(ScheduledTransferDates.ZONE)
        .toLocalTime()
        .isBefore(ScheduledTransferDates.RUN_TIME)) {
      return;
    }
    for (DueRun due : scheduledTransferRepository.findDue(now, batchSize)) {
      run(due);
    }
  }

  @Transactional
  public void cancelExpiredOtp() {
    int cancelled = scheduledTransferRepository.cancelExpired(clock.instant());
    if (cancelled > 0) {
      log.info("인증하지 않고 만료된 예약이체 취소: count={}", cancelled);
    }
  }

  private void run(DueRun due) {
    Optional<ScheduledTransferRun> result;
    try {
      result = executor.execute(due);
    } catch (RuntimeException e) {
      log.error(
          "예약이체 실행 오류: scheduledTransferId={}, dueDate={}",
          due.scheduledTransferId(),
          due.dueDate(),
          e);
      result = recordFailure(due);
    }
    result.ifPresent(this::report);
  }

  private Optional<ScheduledTransferRun> recordFailure(DueRun due) {
    try {
      return executor.recordUnexpectedFailure(due);
    } catch (RuntimeException e) {
      // 적지 못해도 이체는 되돌려졌고 예약은 그대로라 다음 주기에 다시 시도한다.
      log.error(
          "예약이체 실패를 기록하지 못함: scheduledTransferId={}, dueDate={}",
          due.scheduledTransferId(),
          due.dueDate(),
          e);
      return Optional.empty();
    }
  }

  private void report(ScheduledTransferRun run) {
    count(run.getStatus(), 1);
    if (run.getStatus() == RunStatus.SUCCEEDED) {
      return;
    }
    log.warn(
        "예약이체 회차 실행 실패: scheduledTransferId={}, dueDate={}, status={}, failureCode={}",
        run.getScheduledTransferId(),
        run.getDueDate(),
        run.getStatus(),
        run.getFailureCode());
  }

  private void count(RunStatus status, int amount) {
    meterRegistry
        .counter(METRIC, "result", status.name().toLowerCase(Locale.ROOT))
        .increment(amount);
  }
}
