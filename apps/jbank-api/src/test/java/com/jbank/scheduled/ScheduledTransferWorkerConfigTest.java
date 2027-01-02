package com.jbank.scheduled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import com.jbank.scheduled.service.ScheduledTransferRunner;
import com.jbank.scheduled.service.ScheduledTransferWorker;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.TaskScheduler;

/** 예약이체 워커는 운영 api에서만 돌고, 입금 반영 워커와 스레드를 나눠 쓰지 않는다. */
class ScheduledTransferWorkerConfigTest {

  private static final String ENABLED = "jbank.scheduled-transfer.worker.enabled";

  private final ScheduledTransferRunner transferRunner = mock(ScheduledTransferRunner.class);
  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withBean(ScheduledTransferRunner.class, () -> transferRunner)
          .withUserConfiguration(ScheduledTransferWorker.class);

  @Test
  void 설정이_없으면_워커를_띄우지_않는다() {
    runner.run(context -> assertThat(context).doesNotHaveBean(ScheduledTransferWorker.class));
  }

  @Test
  void 켜면_실행이_실패해도_만료_정리와_다음_주기가_돌고_종료하면_멈춘다() {
    doThrow(new IllegalStateException("DB 끊김")).when(transferRunner).runDue();
    runner
        .withPropertyValues(
            ENABLED + "=true", "jbank.scheduled-transfer.worker.poll-interval-ms=20")
        .run(
            context -> {
              ScheduledTransferWorker worker = context.getBean(ScheduledTransferWorker.class);
              assertThat(worker.isRunning()).isTrue();
              verify(transferRunner, timeout(5000).atLeast(2)).runDue();
              verify(transferRunner, timeout(5000).atLeast(2)).cancelExpiredOtp();
              // 스케줄러가 빈이면 @Scheduled 작업까지 이 스레드로 옮겨 온다.
              assertThat(context).doesNotHaveBean(TaskScheduler.class);
              worker.stop();
              assertThat(worker.isRunning()).isFalse();
            });
  }

  @Test
  void 운영_설정은_켜고_배치_프로파일은_끈다() throws IOException {
    assertThat(property("application.yml")).isEqualTo(true);
    assertThat(property("application-batch.yml")).isEqualTo(false);
  }

  private static Object property(String file) throws IOException {
    List<PropertySource<?>> sources =
        new YamlPropertySourceLoader().load(file, new ClassPathResource(file));
    return sources.get(0).getProperty(ENABLED);
  }
}
