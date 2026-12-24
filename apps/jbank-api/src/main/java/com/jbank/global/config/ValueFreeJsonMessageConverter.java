package com.jbank.global.config;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;

/**
 * JSON을 읽지 못했을 때 예외에서 입력값을 뺀다. Jackson 예외 메시지에는 틀린 값이 그대로 들어 있고, Spring MVC는 DEBUG·TRACE에서 그 메시지를
 * 로그로 남긴다. 따옴표를 빠뜨린 비밀번호나 실명번호도 남을 수 있어, 조사에 필요한 원인 종류·필드 경로·위치만 남긴다.
 */
public class ValueFreeJsonMessageConverter extends MappingJackson2HttpMessageConverter {

  public ValueFreeJsonMessageConverter(ObjectMapper objectMapper) {
    super(objectMapper);
  }

  @Override
  public Object read(Type type, Class<?> contextClass, HttpInputMessage inputMessage)
      throws IOException {
    try {
      return super.read(type, contextClass, inputMessage);
    } catch (HttpMessageNotReadableException e) {
      throw withoutValue(e, inputMessage);
    }
  }

  @Override
  protected Object readInternal(Class<?> clazz, HttpInputMessage inputMessage) throws IOException {
    try {
      return super.readInternal(clazz, inputMessage);
    } catch (HttpMessageNotReadableException e) {
      throw withoutValue(e, inputMessage);
    }
  }

  // 원래 예외를 cause로 달지 않는다. 달면 스택 트레이스를 남길 때 입력값이 함께 나온다.
  private static HttpMessageNotReadableException withoutValue(
      HttpMessageNotReadableException original, HttpInputMessage inputMessage) {
    Throwable cause = original.getCause();
    StringBuilder message = new StringBuilder("JSON을 읽을 수 없음: ");
    message.append(cause == null ? "원인 없음" : cause.getClass().getSimpleName());
    if (cause instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
      message.append(", 필드=").append(path(mapping));
    }
    if (cause instanceof JsonProcessingException processing && processing.getLocation() != null) {
      JsonLocation location = processing.getLocation();
      message.append(", 줄=").append(location.getLineNr());
      message.append(", 칸=").append(location.getColumnNr());
    }
    return new HttpMessageNotReadableException(message.toString(), inputMessage);
  }

  private static String path(JsonMappingException exception) {
    return exception.getPath().stream()
        .map(ValueFreeJsonMessageConverter::segment)
        .collect(Collectors.joining("."));
  }

  // Map의 키는 클라이언트가 정한 값이라 남기지 않는다. DTO의 필드 이름은 코드에 있는 이름이라 안전하다.
  private static String segment(JsonMappingException.Reference reference) {
    if (reference.getFieldName() == null) {
      return "[" + reference.getIndex() + "]";
    }
    Object from = reference.getFrom();
    boolean map =
        from instanceof Map || (from instanceof Class<?> type && Map.class.isAssignableFrom(type));
    return map ? "(키)" : reference.getFieldName();
  }
}
