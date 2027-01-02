package com.jbank.auth.config;

import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * {@code @CurrentOperatorId Long}과 {@link OperatorViewer}를 채운다. 역할까지 확인한다. 고객 경로에 실수로 붙이면 고객ID가
 * 운영자ID로 감사 기록에 남기 때문이다.
 */
public class CurrentOperatorIdArgumentResolver implements HandlerMethodArgumentResolver {

  @Override
  public boolean supportsParameter(MethodParameter parameter) {
    return parameter.getParameterType() == OperatorViewer.class
        || (parameter.hasParameterAnnotation(CurrentOperatorId.class)
            && parameter.getParameterType() == Long.class);
  }

  @Override
  public Object resolveArgument(
      MethodParameter parameter,
      ModelAndViewContainer mavContainer,
      NativeWebRequest webRequest,
      WebDataBinderFactory binderFactory) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (!hasAuthority(authentication, "ROLE_OPERATOR")) {
      throw new IllegalStateException("@CurrentOperatorId는 운영자 경로에서만 쓸 수 있습니다");
    }
    Long operatorId = Long.valueOf((String) authentication.getPrincipal());
    return parameter.getParameterType() == OperatorViewer.class
        ? new OperatorViewer(operatorId, hasAuthority(authentication, "ROLE_DEMO"))
        : operatorId;
  }

  private static boolean hasAuthority(Authentication authentication, String name) {
    return authentication.getAuthorities().stream()
        .anyMatch(authority -> name.equals(authority.getAuthority()));
  }
}
