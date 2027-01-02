package com.jbank.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** 앞 작업이 락을 쥔 채 뒤 작업이 실제로 기다리게 만든 뒤 앞 작업을 커밋한다. 두 요청이 겹쳤다는 것을 우연에 맡기지 않는다. */
public final class LockWaits {

  private LockWaits() {}

  public record Outcome<A, B>(A first, B second) {}

  /** first를 커밋하지 않은 상태에서 second를 시작하고, second가 락을 기다리는 것을 DB에서 확인한 뒤 first를 커밋한다. */
  public static <A, B> Outcome<A, B> run(
      TransactionTemplate transactionTemplate,
      JdbcTemplate jdbcTemplate,
      Supplier<A> first,
      Supplier<B> second)
      throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try {
      Future<B>[] waiting = new Future[1];
      A result =
          transactionTemplate.execute(
              status -> {
                A value = first.get();
                waiting[0] = executor.submit(second::get);
                awaitLockWait(jdbcTemplate);
                return value;
              });
      return new Outcome<>(result, waiting[0].get(20, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
    }
  }

  private static void awaitLockWait(JdbcTemplate jdbcTemplate) {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
    Integer waiting = 0;
    while (waiting == 0 && System.nanoTime() < deadline) {
      waiting =
          jdbcTemplate.queryForObject(
              "select count(*) from pg_stat_activity where datname = current_database() and wait_event_type = 'Lock'",
              Integer.class);
    }
    assertThat(waiting).as("뒤 작업이 락을 기다려야 한다").isPositive();
  }
}
