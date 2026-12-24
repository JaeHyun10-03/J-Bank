package com.jbank.global.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 날짜 경계가 결과를 바꾸는 기능이 현재 시각을 읽는 곳. 테스트에서 시각을 고정할 수 있게 빈으로 둔다. */
@Configuration
public class ClockConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
