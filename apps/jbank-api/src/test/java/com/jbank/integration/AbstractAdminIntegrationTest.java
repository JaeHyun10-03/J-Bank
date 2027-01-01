package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.auth.domain.OperatorRole;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 역할별 운영자로 실제 로그인해 운영자 API를 부르는 시험의 공통 기반. */
abstract class AbstractAdminIntegrationTest extends AbstractRoleIntegrationTest {

  /** 역할을 정해 운영자를 만들고 로그인한다. 비밀번호는 이미 바꾼 상태다. */
  protected Session operator(OperatorRole role) throws Exception {
    return operator(role, false);
  }

  protected Session operator(OperatorRole role, boolean passwordChangeRequired) throws Exception {
    String loginId = "op-" + UUID.randomUUID();
    Long id =
        jdbcTemplate.queryForObject(
            "insert into operators (login_id, password_hash, status, role, password_change_required)"
                + " values (?, ?, 'ACTIVE', ?, ?) returning operator_id",
            Long.class,
            loginId,
            passwordEncoder.encode(PASSWORD),
            role.name(),
            passwordChangeRequired);
    return loginOperator(id, loginId);
  }

  protected MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object body)
      throws Exception {
    return request.contentType(MediaType.APPLICATION_JSON).content(json(body));
  }

  protected MockHttpServletResponse call(Session session, MockHttpServletRequestBuilder request)
      throws Exception {
    return mockMvc.perform(withSession(request, session)).andReturn().getResponse();
  }

  /** 성공한 응답의 data. */
  protected JsonNode ok(Session session, MockHttpServletRequestBuilder request) throws Exception {
    MockHttpServletResponse response = call(session, request);
    assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(200, 299);
    return objectMapper.readTree(response.getContentAsString()).path("data");
  }

  /** "409 ACC_007_INVALID_STATUS_TRANSITION"처럼 상태와 오류 코드. 성공이면 상태만. */
  protected String outcome(Session session, MockHttpServletRequestBuilder request)
      throws Exception {
    return outcome(call(session, request));
  }

  protected String outcome(MockHttpServletResponse response) throws Exception {
    String body = response.getContentAsString();
    String code = body.isBlank() ? "" : objectMapper.readTree(body).at("/error/code").asText("");
    return (response.getStatus() + " " + code).trim();
  }
}
