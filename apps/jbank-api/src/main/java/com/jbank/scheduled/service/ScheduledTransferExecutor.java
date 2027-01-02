package com.jbank.scheduled.service;

import com.jbank.global.exception.ErrorCode;
import com.jbank.scheduled.domain.ScheduledTransfer;
import com.jbank.scheduled.domain.ScheduledTransferDates;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import com.jbank.scheduled.repository.DueRun;
import com.jbank.scheduled.repository.ScheduledTransferRepository;
import com.jbank.scheduled.repository.ScheduledTransferRunRepository;
import com.jbank.transfer.dto.ScheduledExecution;
import com.jbank.transfer.service.TransferService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 예약이체 한 회차를 한 트랜잭션으로 실행한다. 이체·원장·입금 대기·회차 결과·다음 예정일이 함께 커밋되거나 함께 되돌려진다. */
@Service
public class ScheduledTransferExecutor {

  private static final Duration RETRY_INTERVAL = Duration.ofHours(1);

  private final ScheduledTransferRepository scheduledTransferRepository;
  private final ScheduledTransferRunRepository runRepository;
  private final TransferService transferService;
  private final Clock clock;

  public ScheduledTransferExecutor(
      ScheduledTransferRepository scheduledTransferRepository,
      ScheduledTransferRunRepository runRepository,
      TransferService transferService,
      Clock clock) {
    this.scheduledTransferRepository = scheduledTransferRepository;
    this.runRepository = runRepository;
    this.transferService = transferService;
    this.clock = clock;
  }

  /**
   * @return 실행한 회차. 다른 서버가 실행 중이거나 이미 끝났거나 취소됐으면 비어 있다.
   */
  @Transactional
  public Optional<ScheduledTransferRun> execute(DueRun due) {
    Optional<ScheduledTransfer> locked =
        scheduledTransferRepository.lockForRun(
            due.scheduledTransferId(), due.dueDate(), clock.instant());
    if (locked.isEmpty()) {
      return Optional.empty();
    }
    ScheduledTransfer scheduledTransfer = locked.get();
    Instant now = clock.instant();
    ScheduledTransferRun run = findOrCreateRun(due, now);

    if (attemptedOnEarlierDay(run, now)) {
      run.giveUp();
      scheduledTransfer.advance(now);
    } else {
      ScheduledExecution result =
          transferService.executeScheduled(
              scheduledTransfer.getFromAccountId(),
              scheduledTransfer.getToAccountId(),
              scheduledTransfer.getAmount(),
              run.getTransactionKey(),
              scheduledTransfer.getMemo());
      if (result.isSucceeded()) {
        run.succeed(result.transactionId(), now);
        scheduledTransfer.advance(now);
      } else if (result.rejectedBy() == ErrorCode.TXN_001_INSUFFICIENT_BALANCE) {
        retryOrFail(scheduledTransfer, run, result.rejectedBy(), now);
      } else {
        // 거래할 수 없는 계좌는 기다려도 풀리지 않는다. 이 회차만 실패로 끝내고 다음 달은 다시 시도한다.
        run.fail(result.rejectedBy().name(), now);
        scheduledTransfer.advance(now);
      }
    }
    return Optional.of(runRepository.save(run));
  }

  /** 예상 밖 오류로 실행이 모두 되돌려진 뒤 새 트랜잭션에서 실패를 적는다. 그 사이 다른 서버가 끝냈거나 고객이 취소했으면 덮어쓰지 않는다. */
  @Transactional
  public Optional<ScheduledTransferRun> recordUnexpectedFailure(DueRun due) {
    Instant now = clock.instant();
    return scheduledTransferRepository
        .lockForRun(due.scheduledTransferId(), due.dueDate(), now)
        .map(
            scheduledTransfer -> {
              ScheduledTransferRun run = findOrCreateRun(due, now);
              retryOrFail(scheduledTransfer, run, ErrorCode.COMMON_006_INTERNAL_ERROR, now);
              return runRepository.save(run);
            });
  }

  private ScheduledTransferRun findOrCreateRun(DueRun due, Instant now) {
    return runRepository
        .findByScheduledTransferIdAndDueDate(due.scheduledTransferId(), due.dueDate())
        .orElseGet(
            () ->
                new ScheduledTransferRun(
                    due.scheduledTransferId(),
                    due.dueDate(),
                    // 예약 번호와 날짜로 만들면 고객이 추측할 수 있어 임의의 값을 쓴다.
                    UUID.randomUUID().toString(),
                    now));
  }

  /** 한 시간 뒤가 첫 시도일 안이면 다시 시도하고, 넘으면 지금 실패로 끝낸다. 밀린 회차도 첫 시도일을 기준으로 같은 기회를 준다. */
  private static void retryOrFail(
      ScheduledTransfer scheduledTransfer,
      ScheduledTransferRun run,
      ErrorCode errorCode,
      Instant now) {
    Instant retryAt = now.plus(RETRY_INTERVAL);
    if (ScheduledTransferDates.today(retryAt).isAfter(firstAttemptDate(run))) {
      run.fail(errorCode.name(), now);
      scheduledTransfer.advance(now);
      return;
    }
    run.retryLater(errorCode.name(), now);
    scheduledTransfer.retryAt(retryAt, now);
  }

  private static boolean attemptedOnEarlierDay(ScheduledTransferRun run, Instant now) {
    return ScheduledTransferDates.today(now).isAfter(firstAttemptDate(run));
  }

  private static LocalDate firstAttemptDate(ScheduledTransferRun run) {
    return ScheduledTransferDates.today(run.getFirstAttemptedAt());
  }
}
