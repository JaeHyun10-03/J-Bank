package com.jbank.global.exception;

import com.jbank.global.response.ApiResponse;
import java.util.Objects;
import org.apache.catalina.connector.ClientAbortException;
import org.redisson.client.RedisException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ApiResponse<Void>> handleValidation(MethodArgumentNotValidException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_001_VALIDATION_FAILED;
    String message =
        ex.getBindingResult().getFieldErrors().stream()
            .findFirst()
            .map(FieldError::getDefaultMessage)
            .orElse(errorCode.getMessage());
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), message));
  }

  // 헤더·쿼리 값에 제약이 있는 메서드는 본문 검증 실패도 이 예외로 온다. 둘 다 첫 메시지를 돌려준다.
  @ExceptionHandler(HandlerMethodValidationException.class)
  public ResponseEntity<ApiResponse<Void>> handleParameterValidation(
      HandlerMethodValidationException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_001_VALIDATION_FAILED;
    String message =
        ex.getAllErrors().stream()
            .map(MessageSourceResolvable::getDefaultMessage)
            .filter(Objects::nonNull)
            .findFirst()
            .orElse(errorCode.getMessage());
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), message));
  }

  @ExceptionHandler(MissingRequestHeaderException.class)
  public ResponseEntity<ApiResponse<Void>> handleMissingHeader(MissingRequestHeaderException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_001_VALIDATION_FAILED;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), ex.getHeaderName() + " 헤더는 필수입니다"));
  }

  // 읽을 수 없는 본문, 타입이 틀린 경로·쿼리 값, 빠진 쿼리 값, 없는 정렬 필드는 클라이언트 오류다. 예외 메시지에는 입력값과 내부 타입
  // 이름이 들어 있어 응답에 넣지 않는다.
  @ExceptionHandler({
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    MissingServletRequestParameterException.class,
    PropertyReferenceException.class
  })
  public ResponseEntity<ApiResponse<Void>> handleMalformedRequest(Exception ex) {
    ErrorCode errorCode = ErrorCode.COMMON_001_VALIDATION_FAILED;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
  public ResponseEntity<ApiResponse<Void>> handleMethodNotAllowed(
      HttpRequestMethodNotSupportedException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_008_METHOD_NOT_ALLOWED;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .headers(ex.getHeaders()) // Allow: 지원하는 메서드
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
  public ResponseEntity<ApiResponse<Void>> handleUnsupportedMediaType(
      HttpMediaTypeNotSupportedException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_009_UNSUPPORTED_MEDIA_TYPE;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .headers(ex.getHeaders()) // Accept: 지원하는 형식
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  @ExceptionHandler(DomainException.class)
  public ResponseEntity<ApiResponse<Void>> handleDomainException(DomainException ex) {
    ErrorCode errorCode = ex.getErrorCode();
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), ex.getMessage()));
  }

  // 횟수 제한과 인증번호는 Redis가 있어야 판단할 수 있다. 닿지 못하면 통과시키지 않고 거절한다.
  @ExceptionHandler(RedisException.class)
  public ResponseEntity<ApiResponse<Void>> handleRedisFailure(RedisException ex) {
    ErrorCode errorCode = ErrorCode.COMMON_011_SERVICE_UNAVAILABLE;
    log.warn("Redis 요청 실패: {}", ex.getClass().getSimpleName());
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  // 매핑 없는 경로가 아래 Exception 처리기로 떨어져 500이 되지 않게 한다.
  @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
  public ResponseEntity<ApiResponse<Void>> handleNotFound(Exception ex) {
    ErrorCode errorCode = ErrorCode.COMMON_004_NOT_FOUND;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ApiResponse<Void>> handleUnexpected(Exception ex) {
    // 응답을 받기 전에 연결을 끊은 것은 서버의 오류가 아니다.
    if (!clientDisconnected(ex)) {
      UnexpectedErrorLog.write(ex);
    }
    ErrorCode errorCode = ErrorCode.COMMON_006_INTERNAL_ERROR;
    return ResponseEntity.status(errorCode.getHttpStatus())
        .body(ApiResponse.error(errorCode.name(), errorCode.getMessage()));
  }

  // Spring의 DisconnectedClientHelper는 메시지("Connection reset by peer")로도 판단해 DB 연결이 끊긴 것까지 포함한다. 그
  // 오류를 놓치지 않게 예외 종류로만 본다.
  private static boolean clientDisconnected(Throwable ex) {
    Throwable current = ex;
    for (int i = 0; i < 10 && current != null; i++) {
      if (current instanceof ClientAbortException) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }
}
