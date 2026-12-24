package com.jbank.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;

class ValueFreeJsonMessageConverterTest {

  private static final String MARK = "SENSITIVE-MARK";

  private final ObjectMapper objectMapper =
      JsonMapper.builder().addModule(new JavaTimeModule()).build();
  private final ValueFreeJsonMessageConverter converter =
      new ValueFreeJsonMessageConverter(objectMapper);

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"birthDate\":\"SENSITIVE-MARK\"}",
        "{\"password\":SENSITIVE-MARK}",
        "\"SENSITIVE-MARK\"",
        "{\"children\":[{\"birthDate\":\"SENSITIVE-MARK\"}]}",
        "{\"dates\":{\"SENSITIVE-MARK\":\"SENSITIVE-MARK\"}}"
      })
  void 예외와_스택_트레이스에_입력값이_없다(String body) {
    Throwable thrown = catchThrowable(() -> read(body, Sample.class));

    assertThat(thrown).isInstanceOf(HttpMessageNotReadableException.class).hasNoCause();
    StringWriter trace = new StringWriter();
    thrown.printStackTrace(new PrintWriter(trace));
    assertThat(trace.toString()).doesNotContain(MARK).doesNotContain("SENSITIVE");
  }

  @Test
  void 필드_경로와_위치를_남긴다() {
    assertThat(catchThrowable(() -> read("{\"birthDate\":\"19900101\"}", Sample.class)))
        .hasMessageContaining("InvalidFormatException")
        .hasMessageContaining("필드=birthDate")
        .hasMessageContaining("줄=1, 칸=");
    assertThat(
            catchThrowable(
                () -> read("{\"children\":[{},{\"birthDate\":\"19900101\"}]}", Sample.class)))
        .hasMessageContaining("필드=children.[1].birthDate");
    // Map의 키는 클라이언트가 정한 값이라 남기지 않는다.
    assertThat(catchThrowable(() -> read("{\"dates\":{\"k1\":\"19900101\"}}", Sample.class)))
        .hasMessageContaining("필드=dates.(키)");
  }

  @Test
  void 타입_정의_오류는_클라이언트_오류로_바꾸지_않는다() {
    Throwable thrown = catchThrowable(() -> read("{\"a\":1}", AbstractSample.class));

    // HttpMessageNotReadableException이 되면 서버 결함이 400으로 나간다.
    assertThat(thrown)
        .isInstanceOf(HttpMessageConversionException.class)
        .isNotInstanceOf(HttpMessageNotReadableException.class);
  }

  @Test
  void 정상_본문은_그대로_읽는다() throws Exception {
    Sample sample =
        (Sample) read("{\"password\":\"pw\",\"birthDate\":\"1990-01-01\"}", Sample.class);

    assertThat(sample.password()).isEqualTo("pw");
    assertThat(sample.birthDate()).isEqualTo(LocalDate.of(1990, 1, 1));
  }

  private Object read(String body, Class<?> type) throws Exception {
    return converter.read(
        type, null, new MockHttpInputMessage(body.getBytes(StandardCharsets.UTF_8)));
  }

  record Sample(
      String password, LocalDate birthDate, List<Sample> children, Map<String, LocalDate> dates) {}

  abstract static class AbstractSample {}
}
