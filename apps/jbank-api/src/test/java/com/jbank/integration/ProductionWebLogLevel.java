package com.jbank.integration;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;

/**
 * 웹 로그를 운영과 같은 INFO로 맞춘다. 로그 등급은 JVM 전체가 함께 쓰므로, TRACE로 켠 다른 시험이 먼저 돌면 그 등급이 남아 프레임워크가 요청 본문까지 적는다.
 */
class ProductionWebLogLevel implements BeforeEachCallback, AfterEachCallback {

  private static final String LOGGER = "org.springframework.web";

  private final LoggingSystem loggingSystem =
      LoggingSystem.get(ProductionWebLogLevel.class.getClassLoader());
  private LogLevel previous;

  @Override
  public void beforeEach(ExtensionContext context) {
    LoggerConfiguration configuration = loggingSystem.getLoggerConfiguration(LOGGER);
    previous = configuration == null ? null : configuration.getConfiguredLevel();
    loggingSystem.setLogLevel(LOGGER, LogLevel.INFO);
  }

  @Override
  public void afterEach(ExtensionContext context) {
    loggingSystem.setLogLevel(LOGGER, previous);
  }
}
