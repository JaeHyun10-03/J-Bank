package com.jbank.scheduled.service;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

/**
 * 예약이체 실행을 1분마다 부른다. api에서만 켜고(로컬 포함) 배치에서는 끈다 — 배치 JVM이 원장 대사와 동시에 잔액을 바꾸지 않게 한다.
 *
 * <p>스레드를 따로 갖는다. {@code @Scheduled}는 스레드 하나를 나눠 써서, 밀린 예약을 실행하는 동안 200ms 주기의 입금 반영(ADR 0012)이 멈춘다.
 * 이 스케줄러를 빈으로 등록하면 {@code @Scheduled}까지 그 스레드로 옮겨 가므로 빈으로 두지 않는다.
 */
@Component
@ConditionalOnProperty(name = "jbank.scheduled-transfer.worker.enabled", havingValue = "true")
public class ScheduledTransferWorker implements SmartLifecycle {

  private static final Logger log = LoggerFactory.getLogger(ScheduledTransferWorker.class);

  private final ScheduledTransferRunner runner;
  private final Duration pollInterval;
  private ThreadPoolTaskScheduler scheduler;

  public ScheduledTransferWorker(
      ScheduledTransferRunner runner,
      @Value("${jbank.scheduled-transfer.worker.poll-interval-ms:60000}") long pollIntervalMs) {
    this.runner = runner;
    this.pollInterval = Duration.ofMillis(pollIntervalMs);
  }

  @Override
  public synchronized void start() {
    scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("scheduled-transfer-");
    // 종료할 때 실행 중인 회차를 끝까지 기다린다. 끊겨도 트랜잭션이 되돌려져 다음 기동에서 다시 실행한다.
    scheduler.setWaitForTasksToCompleteOnShutdown(true);
    scheduler.setAwaitTerminationSeconds(15);
    scheduler.initialize();
    scheduler.scheduleWithFixedDelay(this::poll, pollInterval);
  }

  private void poll() {
    runQuietly("실행", runner::runDue);
    runQuietly("만료 정리", runner::cancelExpiredOtp);
  }

  // DB가 잠시 끊겨도 다음 주기가 돌게 한다.
  private static void runQuietly(String name, Runnable task) {
    try {
      task.run();
    } catch (RuntimeException e) {
      log.error("예약이체 {} 주기 실패, 다음 주기에 재시도", name, e);
    }
  }

  @Override
  public synchronized void stop() {
    if (scheduler != null) {
      scheduler.shutdown();
      scheduler = null;
    }
  }

  @Override
  public synchronized boolean isRunning() {
    return scheduler != null;
  }
}
