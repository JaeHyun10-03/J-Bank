package com.jbank.admin.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class LogMaskTest {

  private static final String HEAD = "2027-01-01 10:40:37.786 UTC [9993] ";

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "DETAIL:  Key (login_id)=(a) b) already exists. | DETAIL:  Key (login_id)=(***) already exists.",
        "DETAIL:  Key (customer_id)=(42) is not present in table \"customers\". | DETAIL:  Key (customer_id)=(***) is not present in table \"customers\".",
        "DETAIL:  Key (id)=(7) is still referenced from table \"accounts\". | DETAIL:  Key (id)=(***) is still referenced from table \"accounts\".",
        "DETAIL:  Key (reason)=(홍길동 | DETAIL:  Key (reason)=(***",
        "DETAIL:  Key (reason)=(홍길동 (서울) | DETAIL:  Key (reason)=(***)",
        "DETAIL:  Key (reason)=(홍) 길동 | DETAIL:  Key (reason)=(***",
        "DETAIL:  Failing row contains (1, 홍길동, kim01, (x)). | DETAIL:  Failing row contains (***).",
        "DETAIL:  Failing row contains (1, 홍길동 | DETAIL:  Failing row contains (***",
        "DETAIL:  parameters: $1 = 'kim01', $2 = NULL, $3 = 'O''Neil' | DETAIL:  parameters: $1 = '***', $2 = NULL, $3 = '***'",
        "DETAIL:  parameters: $1 = 'kim | DETAIL:  parameters: $1 = '***",
        "ERROR:  invalid input syntax for type bigint: \"홍\"길동\" | ERROR:  invalid input syntax for type bigint: \"***\"",
        "ERROR:  invalid input syntax for type bigint: \"홍 | ERROR:  invalid input syntax for type bigint: \"***",
        "ERROR:  value \"99999\" is out of range for type integer | ERROR:  value \"***\" is out of range for type integer",
        "DETAIL:  Token \"홍\"길동\" is invalid. | DETAIL:  Token \"***\" is invalid.",
        "DETAIL:  Expected \":\", but found \"홍길동\". | DETAIL:  Expected \":\", but found \"***\".",
        "CONTEXT:  JSON data, line 1: {name: 홍길동... | CONTEXT:  JSON data, line 1: ***",
        "DETAIL:  Key (reason)=(홍길동 JSON data, line 1: x) already exists. | DETAIL:  Key (reason)=(***) already exists.",
        "DETAIL:  parameters: $1 = 'kim01', $2 = 'JSON data, line 1: x' | DETAIL:  parameters: $1 = '***', $2 = '***'",
        "DETAIL:  Token \"홍\" 길동 JSON data, line 1: x\" is invalid. | DETAIL:  Token \"***\" is invalid.",
        "DETAIL:  Key (reason)=(홍) already exists 길동 JSON data, line 1: x) already exists. | DETAIL:  Key (reason)=(***) already exists.",
        "LOG:  110-000001-3 JSON data, line 1: x | LOG:  *** JSON data, line 1: ***",
        "STATEMENT:  select * from customers where login_id = 'kim01' and n = 'a''b' and id = 42 | STATEMENT:  select * from customers where login_id = '***' and n = '***' and id = 42",
        "STATEMENT:  select 'kim'' and | STATEMENT:  select '***",
        "ERROR:  duplicate key value violates unique constraint \"uk_login_id\" | ERROR:  duplicate key value violates unique constraint \"uk_login_id\"",
      })
  void DB_로그의_값을_가린다(String line, String expected) {
    assertThat(LogMask.databaseLine(HEAD + line)).isEqualTo(HEAD + expected);
  }

  @ParameterizedTest
  @ValueSource(strings = {"\t길동) already exists.", "kim01", "", "2027-01-01 홍길동", "ERROR:  홍길동"})
  void DB_로그에서_앞줄에_이어진_줄은_통째로_가린다(String line) {
    assertThat(LogMask.databaseLine(line)).isEqualTo("***");
  }

  @Test
  void 교착의_상세_줄은_보여주되_값은_가린다() {
    assertThat(
            LogMask.databaseLine(
                "\tProcess 67: UPDATE accounts SET memo = '홍길동' WHERE account_id = 42"))
        .isEqualTo("\tProcess 67: UPDATE accounts SET memo = '***' WHERE account_id = 42");
  }

  @Test
  void 메시지에_든_DB_오류의_이어진_줄을_가리고_스택은_남긴다() {
    String text =
        """
        org.postgresql.util.PSQLException: ERROR: duplicate key value violates unique constraint "uk"
          Detail: Key (reason)=(홍길동
        at 서울 강남구
        at home (집)
        둘째 줄) already exists.] [insert into memo (reason) values (?)]; constraint [uk]
        \tat org.postgresql.core.v3.QueryExecutorImpl.receiveErrorResponse(QueryExecutorImpl.java:2733)
        \tat java.base/java.lang.Thread.run(Thread.java:1583)
        \t... 12 more
        Caused by: java.lang.IllegalStateException: 정상 문장
        다음 줄은 그대로""";

    assertThat(LogMask.text(text))
        .isEqualTo(
            """
            org.postgresql.util.PSQLException: ERROR: duplicate key value violates unique constraint "uk"
              Detail: Key (reason)=(***
            ***
            ***
            ***
            \tat org.postgresql.core.v3.QueryExecutorImpl.receiveErrorResponse(QueryExecutorImpl.java:2733)
            \tat java.base/java.lang.Thread.run(Thread.java:1583)
            \t... 12 more
            Caused by: java.lang.IllegalStateException: 정상 문장
            다음 줄은 그대로""");
  }

  @ParameterizedTest
  @ValueSource(strings = {"-", "_", "a", "\"", "token="})
  void 토큰_앞에_무엇이_붙어도_가린다(String before) {
    assertThat(LogMask.text(before + "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc"))
        .isEqualTo(before + "***");
  }

  @Test
  void JSON_오류의_앞에_든_값도_가리고_다음_줄의_스택은_남긴다() {
    assertThat(
            LogMask.text(
                """
                name='kim01' JSON data, line 1: {"name":"홍길동
                서울"}
                \tat com.jbank.Foo.bar(Foo.java:1)"""))
        .isEqualTo(
            """
            name='***' JSON data, line 1: ***
            ***
            \tat com.jbank.Foo.bar(Foo.java:1)""");
  }

  @Test
  void Hibernate가_감싼_한_줄짜리_오류도_가린다() {
    assertThat(
            LogMask.text(
                "could not execute statement [ERROR: null value\n  Detail: Failing row contains (1, 홍길동, kim01).]"
                    + " [insert into customers (name) values (?)]; SQL [insert into customers]"))
        .doesNotContain("홍길동", "kim01");
  }

  @Test
  void 닫히지_않은_따옴표의_다음_줄까지_가린다() {
    assertThat(LogMask.text("SQL [select 'kim\n01' from x]\n\tat com.jbank.A.b(A.java:1)"))
        .isEqualTo("SQL [select '***\n***\n\tat com.jbank.A.b(A.java:1)");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "110-000001-3",
        "1100000013",
        "900101-1234567",
        "9001011234567",
        "010-1234-5678",
        "01012345678",
        "010 1234 5678",
        "011.123.4567",
        "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc-_123",
        "Bearer abcdefgh12345",
        "bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc",
      })
  void 번호와_토큰_꼴을_가린다(String value) {
    assertThat(LogMask.text("앞 " + value + " 뒤")).isEqualTo("앞 *** 뒤");
    assertThat(LogMask.text("x=" + value + ",y")).isEqualTo("x=***,y");
    assertThat(LogMask.databaseLine(HEAD + "LOG:  " + value)).isEqualTo(HEAD + "LOG:  ***");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "계좌 42, 거래 123456789, 고객 7",
        "0b9b1c52-1234-4678-9012-123456789012",
        "a0101234-5678-4123-8123-010123456789",
        "2027-01-01T10:40:37.123456789Z",
        "2027-01-01T10:40:37.123456+09:00",
        "1200000000.00",
        "잔액 1200000000.00, 이자 12345678901234567.00",
        "DataIntegrityViolationException: can't execute, doesn't match",
        "GET /api/v1/accounts/{accountId} 200 12ms",
        "127.0.0.1:5432, 10.0.0.12",
      })
  void 그대로_둘_값은_바꾸지_않는다(String text) {
    assertThat(LogMask.text(text)).isEqualTo(text);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a",
        "1",
        "'",
        "''",
        "(",
        "=()",
        "eyJ",
        "eyJ.",
        "Bearer ",
        "invalid input",
        "at a.",
        "1-",
        "-1",
        "01012",
        "Key (a)=(b) ",
        "0a-",
        "\"",
        "\n",
        "ERROR: \n",
        " ",
        "1.",
        "aaaaaaaa-aaaa-",
      })
  void 십만_자도_1초_안에_끝난다(String unit) {
    String text = unit.repeat(100_000 / unit.length());

    assertTimeoutPreemptively(
        Duration.ofSeconds(1),
        () -> {
          LogMask.text(text);
          LogMask.databaseLine(HEAD + "ERROR:  " + text);
        });
  }
}
