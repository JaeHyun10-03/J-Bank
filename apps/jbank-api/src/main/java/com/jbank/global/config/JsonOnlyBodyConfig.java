package com.jbank.global.config;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.yaml.MappingJackson2YamlHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * API 계약의 본문 형식은 JSON뿐이다. springdoc이 끌어온 YAML 모듈 때문에 Spring이 YAML 변환기를 자동으로 등록하므로, 계약에 없는 형식이 해석되지
 * 않게 뺀다. YAML 요청은 415가 된다.
 */
@Configuration
public class JsonOnlyBodyConfig implements WebMvcConfigurer {

  @Override
  public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
    converters.removeIf(MappingJackson2YamlHttpMessageConverter.class::isInstance);
  }
}
