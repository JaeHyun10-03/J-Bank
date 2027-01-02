package com.jbank.batch.closing;

import com.jbank.common.BankDay;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

/** 기준일까지 밀린 날을 이른 날부터 하나씩 마감한다. 막히면 그날에서 멈추고 잡을 실패시킨다. 앞날의 잔액이 확정되지 않으면 뒤의 날도 확정할 수 없다. */
public class DailyClosingTasklet implements Tasklet {

  private static final Logger log = LoggerFactory.getLogger(DailyClosingTasklet.class);

  // 자정 직전에 시작한 거래는 그날의 시각을 가지고 자정 뒤에 저장된다. 바로 마감하면 늦은 거래가 늘어난다.
  static final Duration SETTLE_TIME = Duration.ofMinutes(10);

  private final DailyClosingService closingService;
  private final LocalDate runDate;
  private final Clock clock;

  public DailyClosingTasklet(DailyClosingService closingService, LocalDate runDate, Clock clock) {
    this.closingService = closingService;
    this.runDate = runDate;
    this.clock = clock;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    OffsetDateTime closableAt = BankDay.startOf(runDate.plusDays(1)).plus(SETTLE_TIME);
    if (clock.instant().isBefore(closableAt.toInstant())) {
      throw new IllegalStateException(
          "아직 마감할 수 없는 날입니다: 기준일=" + runDate + ", 마감 가능 시각=" + closableAt);
    }
    int closedDays = 0;
    Optional<ClosingResult> next = closingService.closeNext(runDate);
    while (next.isPresent()) {
      ClosingResult result = next.get();
      if (result.blocked()) {
        log.warn(
            "일마감 막힘: 기준일={}, 이유={}, 어긋난 거래 {}건",
            result.date(),
            result.blockedReason(),
            result.mismatchCount());
        throw new IllegalStateException(
            "일마감이 막혔습니다: 기준일=" + result.date() + ", 이유=" + result.blockedReason());
      }
      log.info("일마감 완료: 기준일={}, 늦게 들어온 기록 {}건", result.date(), result.lateEntryCount());
      closedDays++;
      next = closingService.closeNext(runDate);
    }
    log.info("일마감 끝: 기준일={}까지, 이번에 마감한 날 {}일", runDate, closedDays);
    return RepeatStatus.FINISHED;
  }
}
