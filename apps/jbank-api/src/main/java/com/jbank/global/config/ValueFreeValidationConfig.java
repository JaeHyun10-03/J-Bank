package com.jbank.global.config;

import jakarta.validation.ConstraintViolation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Validator;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 검증 실패 예외의 메시지에는 "rejected value [입력값]"이 들어가고, Spring MVC는 DEBUG·TRACE에서 그 메시지를 로그로 남긴다. OTP 같은 값이
 * 로그로 새지 않게 거절된 값을 가린다. 필드 이름과 어긴 규칙은 그대로 남는다.
 */
@Configuration
public class ValueFreeValidationConfig implements WebMvcConfigurer {

  private static final String MASK = "***";

  private final ObjectProvider<jakarta.validation.Validator> validator;

  public ValueFreeValidationConfig(ObjectProvider<jakarta.validation.Validator> validator) {
    this.validator = validator;
  }

  @Override
  public Validator getValidator() {
    return new SpringValidatorAdapter(validator.getObject()) {
      @Override
      protected Object getRejectedValue(
          String field, ConstraintViolation<Object> violation, BindingResult bindingResult) {
        // 값이 없었다는 사실은 민감하지 않고 조사에 쓸모가 있어 null은 그대로 둔다.
        return super.getRejectedValue(field, violation, bindingResult) == null ? null : MASK;
      }
    };
  }
}
