package com.jbank.auth.config;

import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/** 역할까지 확인한다. 고객 경로에 실수로 붙이면 고객ID가 운영자ID로 감사 기록에 남기 때문이다. */
public class CurrentOperatorIdArgumentResolver implements HandlerMethodArgumentResolver {

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return parameter.hasParameterAnnotation(CurrentOperatorId.class)
        && parameter.getParameterType() == Long.class;
  }

  @Override
  public Object resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    boolean operator =
        authentication.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_OPERATOR".equals(authority.getAuthority()));
    if (!operator) {
      throw new IllegalStateException("@CurrentOperatorId는 운영자 경로에서만 쓸 수 있습니다");
    }
    return Long.valueOf((String) authentication.getPrincipal());
  }
}
