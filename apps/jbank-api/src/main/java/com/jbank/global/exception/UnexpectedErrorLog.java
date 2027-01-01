package com.jbank.global.exception;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 예상하지 못한 오류를 메시지 없이 남긴다.
 *
 * <p>예외 메시지에는 고객이 넣은 값이 들어 있다(예: 제약 위반의 {@code Key (phone)=(010-…)}). 그래서 원인까지의 예외 종류와 스택만 남기고, DB
 * 오류는 원인을 좁힐 수 있게 SQL 상태와 제약 이름을 더한다.
 */
public final class UnexpectedErrorLog {

  private static final Logger log = LoggerFactory.getLogger(UnexpectedErrorLog.class);

  // 원인 사슬이 서로를 가리켜도 끝나게 한다.
  private static final int MAX_CAUSES = 10;
  // 도커는 16KB가 넘는 로그 한 줄을 나눈다. 바깥쪽 프레임은 늘 같은 서버 코드라 잘라도 조사에 지장이 없다.
  private static final int MAX_FRAMES = 60;
  // 제약 이름은 우리 스키마의 이름이라 입력값이 아니다. PostgreSQL은 입력값(Detail)보다 먼저 적는다.
  private static final Pattern CONSTRAINT = Pattern.compile("constraint \"([A-Za-z0-9_]{1,63})\"");

  private UnexpectedErrorLog() {}

  public static void write(Throwable error) {
    log.atError()
        .addKeyValue("error.type", rootCause(error).getClass().getName())
        .addKeyValue("error.stack_trace", stackOf(error))
        .log("예상하지 못한 오류: {}", describe(error));
  }

  private static Throwable rootCause(Throwable error) {
    Throwable current = error;
    for (int i = 0; i < MAX_CAUSES && current.getCause() != null; i++) {
      current = current.getCause();
    }
    return current;
  }

  private static String stackOf(Throwable error) {
    StringWriter text = new StringWriter();
    PrintWriter out = new PrintWriter(text);
    StackTraceElement[] outer = {};
    Throwable current = error;
    for (int i = 0; i < MAX_CAUSES && current != null; i++) {
      out.println((i == 0 ? "" : "Caused by: ") + describe(current));
      StackTraceElement[] frames = current.getStackTrace();
      int common = commonTail(frames, outer);
      int shown = Math.min(frames.length - common, MAX_FRAMES);
      for (int f = 0; f < shown; f++) {
        out.println("\tat " + frames[f]);
      }
      if (shown < frames.length) {
        out.println("\t... " + (frames.length - shown) + " more");
      }
      outer = frames;
      current = current.getCause();
    }
    return text.toString();
  }

  // 원인의 바깥쪽 프레임은 감싼 예외와 같다. 자바의 기본 출력처럼 겹치는 부분을 줄인다.
  private static int commonTail(StackTraceElement[] frames, StackTraceElement[] outer) {
    int common = 0;
    while (common < frames.length
        && common < outer.length
        && frames[frames.length - 1 - common].equals(outer[outer.length - 1 - common])) {
      common++;
    }
    return common;
  }

  private static String describe(Throwable error) {
    String type = error.getClass().getName();
    if (!(error instanceof SQLException sql)) {
      return type;
    }
    Matcher constraint = CONSTRAINT.matcher(sql.getMessage() == null ? "" : sql.getMessage());
    return type
        + " [SQLState="
        + sql.getSQLState()
        + (constraint.find() ? ", 제약=" + constraint.group(1) : "")
        + "]";
  }
}
