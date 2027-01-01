package com.jbank.global.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.global.response.ApiResponse;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.ConversionNotSupportedException;
import org.springframework.core.MethodParameter;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.method.annotation.ExceptionHandlerMethodResolver;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  @Test
  void DomainException은_보유한_ErrorCode의_HTTP상태와_코드로_변환된다() {
    // given
    DomainException exception = new DomainException(ErrorCode.ACC_001_DUPLICATE_RESIDENT_REG_NO);

    // when
    ResponseEntity<ApiResponse<Void>> response = handler.handleDomainException(exception);

    // then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody().success()).isFalse();
    assertThat(response.getBody().error().code()).isEqualTo("ACC_001_DUPLICATE_RESIDENT_REG_NO");
  }

  @Test
  void 필수_헤더가_없으면_400으로_변환된다() throws NoSuchMethodException {
    // given
    MethodParameter parameter =
        new MethodParameter(
            GlobalExceptionHandlerTest.class.getDeclaredMethod("sample", String.class), 0);
    MissingRequestHeaderException exception =
        new MissingRequestHeaderException("Idempotency-Key", parameter);

    // when
    ResponseEntity<ApiResponse<Void>> response = handler.handleMissingHeader(exception);

    // then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getBody().error().code()).isEqualTo("COMMON_001_VALIDATION_FAILED");
  }

  @Test
  void 매핑_없는_경로는_404_COMMON_004로_변환된다() {
    // given
    NoResourceFoundException noResource =
        new NoResourceFoundException(HttpMethod.GET, "actuator/prometheus");
    NoHandlerFoundException noHandler =
        new NoHandlerFoundException("GET", "/actuator/unknown", new HttpHeaders());

    // when
    ResponseEntity<ApiResponse<Void>> resourceResponse = handler.handleNotFound(noResource);
    ResponseEntity<ApiResponse<Void>> handlerResponse = handler.handleNotFound(noHandler);

    // then
    assertThat(resourceResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(resourceResponse.getBody().error().code()).isEqualTo("COMMON_004_NOT_FOUND");
    assertThat(handlerResponse.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(handlerResponse.getBody().error().code()).isEqualTo("COMMON_004_NOT_FOUND");
  }

  @Test
  void 교착_40P01은_전용_매핑_없이_500_COMMON_006으로_변환된다() {
    // given: 교착으로 실패한 락 조회(교착 재현 실험의 unsorted-for-update)
    CannotAcquireLockException exception =
        new CannotAcquireLockException(
            "could not execute statement", new SQLException("deadlock detected", "40P01"));

    // when
    ResponseEntity<ApiResponse<Void>> response = handler.handleUnexpected(exception);

    // then
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody().error().code()).isEqualTo("COMMON_006_INTERNAL_ERROR");
  }

  @Test
  void 서버_결함은_4xx_처리기로_연결되지_않는다() {
    // 메서드를 직접 부르지 않고, Spring이 예외 타입으로 고르는 처리기를 확인한다.
    ExceptionHandlerMethodResolver resolver =
        new ExceptionHandlerMethodResolver(GlobalExceptionHandler.class);

    for (Exception serverFault :
        new Exception[] {
          new IllegalStateException("서버 결함"),
          // DTO 타입 정의가 잘못된 경우다. 읽을 수 없는 본문(HttpMessageNotReadableException)의 부모 타입이다.
          new HttpMessageConversionException("Type definition error"),
          new ConversionNotSupportedException("값", Object.class, null)
        }) {
      assertThat(resolver.resolveMethod(serverFault).getName())
          .as(serverFault.getClass().getSimpleName())
          .isEqualTo("handleUnexpected");
    }
    assertThat(handler.handleUnexpected(new IllegalStateException("서버 결함")).getStatusCode())
        .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
  }

  private void sample(@RequestHeader("Idempotency-Key") String key) {}
}
