package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jbank.auth.jwt.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 체험 설정을 적지 않은 서버(REQ-05). 기본은 꺼짐이다. */
class DemoOperatorDisabledIntegrationTest extends AbstractAdminIntegrationTest {

  @Autowired private JwtTokenProvider jwtTokenProvider;

  @Test
  void 기본은_꺼짐이라_로그인은_404이고_켜져_있을_때_받은_토큰도_401이다() throws Exception {
    Long id = demoOperatorId();
    long version =
        jdbcTemplate.queryForObject(
            "select token_version from operators where operator_id = ?", Long.class, id);
    Cookie token = new Cookie("operator_token", jwtTokenProvider.createDemoToken(id, version));

    assertThat(
            outcome(
                mockMvc.perform(post("/api/v1/admin/auth/demo-login")).andReturn().getResponse()))
        .isEqualTo("404 COMMON_004_NOT_FOUND");
    assertThat(
            outcome(
                mockMvc.perform(get("/api/v1/admin/me").cookie(token)).andReturn().getResponse()))
        .isEqualTo("401 COMMON_002_UNAUTHORIZED");
  }
}
