package com.jbank.admin.log;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로그에 섞인 고객의 값을 가린다. DB 오류의 상세는 값을 그대로 적고, 값에 줄바꿈이나 괄호가 들 수 있어 어디까지가 값인지 확실하지 않으면 더 넓게 가린다. 모르는 형식의
 * 값까지 모두 찾지는 못한다.
 */
final class LogMask {

  private static final String MASK = "***";

  /** DB 로그에서 한 기록이 시작하는 줄. */
  static final Pattern DATABASE_HEAD =
      Pattern.compile(
          "^\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)? \\S+ (?=\\[\\d+\\] ([A-Z]+\\d?):)");

  // 교착이 났을 때 DETAIL에 이어지는 줄. 누가 무엇을 기다렸는지가 들어 있다.
  private static final Pattern DEADLOCK_PROCESS = Pattern.compile("^\\s*Process \\d+: ");

  private static final Pattern STACK_LINE =
      Pattern.compile(
          "^\\s*(?:at [\\w.$/@-]*\\.[\\w$<>]+\\(|(?:Caused by|Suppressed): [\\w$]+\\.[\\w.$]+(?::|$)|\\.\\.\\. \\d+ )");
  private static final Pattern DATABASE_FIELD =
      Pattern.compile("^\\s*(?:Detail|Hint|Position|Where): ");
  private static final Pattern DATABASE_ERROR =
      Pattern.compile("\\b(?:ERROR|FATAL|PANIC|Detail|Hint|Where):\\s");

  private static final Pattern DETAIL_VALUE = Pattern.compile("=\\(|contains \\(");
  private static final String[] AFTER_DETAIL_VALUE = {
    " already exists", " is not present", " is still referenced"
  };
  // 반복 횟수를 막아 두지 않으면 긴 줄에서 검사 시간이 길이의 제곱으로 늘어난다.
  private static final Pattern INPUT_VALUE =
      Pattern.compile(
          "(?:(?:invalid input|invalid value|out of range)[^\"\\n]{0,200}|\\bvalue |\\bToken |but found )\"");

  // JSON 오류는 입력한 문서의 일부를 따옴표 없이 적는다.
  private static final Pattern JSON_INPUT = Pattern.compile("JSON data, line \\d+: ");

  // 앞의 갈래(UUID, 시각, 소수점이 붙은 금액)는 그대로 둘 값이다. 먼저 맞춰서 뒤의 갈래가 그 일부를 가리지 않게 한다.
  private static final Pattern NUMBERS_AND_TOKENS =
      Pattern.compile(
          "(?<keep>\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b"
              + "|\\b\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}(?::\\d{2}(?:\\.\\d{1,9})?)?"
              + "|(?<!\\d)\\d{1,17}\\.\\d{1,4}(?![\\d.]))"
              + "|(?<!\\d)\\d{3}-\\d{6,}-\\d(?!\\d)"
              + "|(?<!\\d)\\d{6}-\\d{7}(?!\\d)"
              + "|(?<!\\d)01[016789][-. ]?\\d{3,4}[-. ]?\\d{4}(?!\\d)"
              + "|(?<!\\d)\\d{10,}"
              + "|eyJ[\\w-]{5,}+(?:\\.[\\w-]*+)*+"
              + "|(?i:\\bbearer)\\s{1,10}[\\w.~+/=-]{8,}+");

  private LogMask() {}

  /** PostgreSQL이 남긴 한 줄. 여러 줄짜리 기록은 줄마다 따로 저장돼 있다. */
  static String databaseLine(String line) {
    if (!DATABASE_HEAD.matcher(line).find() && !DEADLOCK_PROCESS.matcher(line).find()) {
      // 앞줄에서 이어진 값이나 SQL이다. 어디부터가 값인지 알 수 없다.
      return MASK;
    }
    return maskLine(line, true).text();
  }

  /** 서버와 배치의 메시지나 스택. 여러 줄일 수 있다. */
  static String text(String text) {
    List<String> masked = new ArrayList<>();
    boolean valueMayContinue = false;
    for (String line : text.split("\n", -1)) {
      if (valueMayContinue
          && !STACK_LINE.matcher(line).find()
          && !DATABASE_FIELD.matcher(line).find()) {
        masked.add(MASK);
        continue;
      }
      Masked result = maskLine(line, false);
      masked.add(result.text());
      valueMayContinue = result.open() || DATABASE_ERROR.matcher(line).find();
    }
    return String.join("\n", masked);
  }

  /**
   * @param open 값이 이 줄에서 끝나지 않았는가
   */
  private record Masked(String text, boolean open) {}

  private static Masked maskLine(String line, boolean database) {
    // 줄 전체를 먼저 가린다. JSON 문구는 고객이 넣은 값 안에도 있을 수 있어, 그 자리에서 먼저 자르면 값의 진짜 끝을 잃는다.
    Masked masked = maskValues(line, database);
    Matcher json = JSON_INPUT.matcher(masked.text());
    return json.find() ? new Masked(masked.text().substring(0, json.end()) + MASK, true) : masked;
  }

  private static Masked maskValues(String line, boolean database) {
    Masked detail = maskDetailValue(line);
    Masked input = maskInputValue(detail.text());
    Masked quoted = maskQuoted(input.text(), database);
    String text =
        NUMBERS_AND_TOKENS
            .matcher(quoted.text())
            .replaceAll(m -> Matcher.quoteReplacement(m.group("keep") != null ? m.group() : MASK));
    return new Masked(text, detail.open() || input.open() || quoted.open());
  }

  /** {@code Key (login_id)=(값) already exists.}의 값. 값 안에 괄호가 있을 수 있어 끝으로 볼 수 있는 마지막 괄호까지 가린다. */
  private static Masked maskDetailValue(String line) {
    Matcher start = DETAIL_VALUE.matcher(line);
    if (!start.find()) {
      return new Masked(line, false);
    }
    for (int close = line.lastIndexOf(')');
        close >= start.end();
        close = line.lastIndexOf(')', close - 1)) {
      if (endsDetailValue(line, close + 1)) {
        return new Masked(line.substring(0, start.end()) + MASK + line.substring(close), false);
      }
    }
    return new Masked(line.substring(0, start.end()) + MASK, true);
  }

  private static boolean endsDetailValue(String line, int after) {
    for (String phrase : AFTER_DETAIL_VALUE) {
      if (line.startsWith(phrase, after)) {
        return true;
      }
    }
    return line.length() - after <= 2 && line.substring(after).replace(".", "").isBlank();
  }

  /** {@code invalid input syntax for type bigint: "값"}의 값. */
  private static Masked maskInputValue(String line) {
    Matcher start = INPUT_VALUE.matcher(line);
    if (!start.find()) {
      return new Masked(line, false);
    }
    int close = line.lastIndexOf('"');
    boolean open = close < start.end();
    return new Masked(
        line.substring(0, start.end()) + MASK + (open ? "" : line.substring(close)), open);
  }

  /** 작은따옴표 안의 글자. SQL은 값 안의 따옴표를 두 번 적는다. */
  private static Masked maskQuoted(String line, boolean database) {
    StringBuilder masked = new StringBuilder(line.length());
    int from = 0;
    for (int open = line.indexOf('\''); open >= 0; open = line.indexOf('\'', from)) {
      if (!database && isApostrophe(line, open)) {
        masked.append(line, from, open + 1);
        from = open + 1;
        continue;
      }
      int close = line.indexOf('\'', open + 1);
      while (close >= 0 && close + 1 < line.length() && line.charAt(close + 1) == '\'') {
        close = line.indexOf('\'', close + 2);
      }
      masked.append(line, from, open + 1).append(MASK);
      if (close < 0) {
        return new Masked(masked.toString(), true);
      }
      masked.append('\'');
      from = close + 1;
    }
    return new Masked(masked.append(line.substring(from)).toString(), false);
  }

  /** {@code can't}의 따옴표. */
  private static boolean isApostrophe(String line, int at) {
    return at > 0
        && at + 1 < line.length()
        && Character.isLowerCase(line.charAt(at - 1))
        && Character.isLowerCase(line.charAt(at + 1));
  }
}
