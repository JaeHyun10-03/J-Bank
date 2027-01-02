package com.jbank.batch.closing;

import com.jbank.batch.lock.SingleInstanceJobExecutionListener;
import java.time.Clock;
import java.time.LocalDate;
import org.redisson.api.RedissonClient;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

/** 일마감 배치. 판정과 합산을 DB에서 한 번에 하므로 청크가 아닌 Tasklet 스텝 하나로 구성한다. */
@Configuration
public class DailyClosingJobConfig {

  @Bean
  public Job dailyClosingJob(
      JobRepository jobRepository, Step dailyClosingStep, RedissonClient redissonClient) {
    return new JobBuilder("dailyClosingJob", jobRepository)
        .start(dailyClosingStep)
        .listener(new SingleInstanceJobExecutionListener(redissonClient))
        .build();
  }

  @Bean
  public Step dailyClosingStep(
      JobRepository jobRepository,
      PlatformTransactionManager transactionManager,
      DailyClosingTasklet dailyClosingTasklet) {
    return new StepBuilder("dailyClosingStep", jobRepository)
        .tasklet(dailyClosingTasklet, transactionManager)
        .build();
  }

  @Bean
  @StepScope
  public DailyClosingTasklet dailyClosingTasklet(
      DailyClosingService closingService,
      @Value("#{jobParameters['runDate']}") String runDate,
      Clock clock) {
    return new DailyClosingTasklet(closingService, LocalDate.parse(runDate), clock);
  }
}
