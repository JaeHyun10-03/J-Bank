package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbank.auth.dto.LoginRequest;
import com.jbank.auth.dto.OperatorLoginRequest;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;

/** 운영자 로그인·잠금·로그아웃(REQ-01). */
class OperatorAuthIntegrationTest extends AbstractRoleIntegrationTest {

  @Test
  void 환경변수로_만든_최초_운영자가_로그인하면_쿠키_두_개를_약속한_속성으로_받는다() throws Exception {
    MockHttpServletResponse response =
        login(BOOTSTRAP_LOGIN_ID, PASSWORD)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.loginId").value(BOOTSTRAP_LOGIN_ID))
            .andExpect(jsonPath("$.data.expiresAt").isNotEmpty())
            .andReturn()
            .getResponse();

    assertThat(response.getHeaders("Set-Cookie")).hasSize(2);
    assertCookie(response.getCookie("operator_token"), true, 1800);
    assertCookie(response.getCookie("OPERATOR-XSRF-TOKEN"), false, 1800);
  }

  @Test
  void 없는_ID와_틀린_비밀번호와_비활성_계정은_같은_응답이고_5회_뒤_똑같이_잠긴다() throws Exception {
    Long operatorId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    Long disabledId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    String existing = saveOperator(operatorId);
    String disabled = saveOperator(disabledId);
    jdbcTemplate.update(
        "update operators set status = 'DISABLED' where operator_id = ?", disabledId);

    String wrongPassword = failFiveTimesThenLocked(existing, "wrong-password");
    String unknownId = failFiveTimesThenLocked("없는-" + UUID.randomUUID(), PASSWORD);
    String disabledOperator = failFiveTimesThenLocked(disabled, PASSWORD);

    assertThat(unknownId).isEqualTo(wrongPassword);
    assertThat(disabledOperator).isEqualTo(wrongPassword);
    // 잠긴 뒤에는 맞는 비밀번호도 거절한다.
    login(existing, PASSWORD).andExpect(status().isLocked());
  }

  @Test
  void 운영자_로그인이_잠겨도_로그인ID가_같은_고객은_로그인할_수_있다() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    for (int i = 0; i < 5; i++) {
      login(customer.getLoginId(), "wrong-password").andExpect(status().isUnauthorized());
    }
    login(customer.getLoginId(), PASSWORD).andExpect(status().isLocked());

    mockMvc
        .perform(
            post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new LoginRequest(customer.getLoginId(), PASSWORD))))
        .andExpect(status().isOk());
  }

  @Test
  void 네_번_틀린_뒤_성공하면_실패_횟수가_초기화된다() throws Exception {
    String loginId = saveOperator(saveCustomer(KycGrade.GENERAL).getCustomerId());
    for (int round = 0; round < 2; round++) {
      for (int i = 0; i < 4; i++) {
        login(loginId, "wrong-password").andExpect(status().isUnauthorized());
      }
      login(loginId, PASSWORD).andExpect(status().isOk());
    }
  }

  // 상한 안쪽은 "틀린 비밀번호"(401), 바깥은 형식 오류(400)다. 형식 오류는 실패로 세지 않는다.
  @ParameterizedTest
  @CsvSource({"50,72,401", "51,72,400", "50,73,400"})
  void 길이_상한을_넘으면_400이고_실패_횟수를_저장하지_않는다(int idLength, int passwordLength, int expected)
      throws Exception {
    String loginId =
        (UUID.randomUUID().toString() + UUID.randomUUID()).substring(0, Math.min(idLength, 72));
    for (int i = 0; i < 5; i++) {
      login(loginId, "p".repeat(passwordLength)).andExpect(status().is(expected));
    }

    login(loginId, "p".repeat(passwordLength)).andExpect(status().is(expected == 401 ? 423 : 400));
    if (expected == 400 && idLength <= 50) {
      login(loginId, "p".repeat(72)).andExpect(status().isUnauthorized());
    }
  }

  @ParameterizedTest
  @CsvSource(
      value = {"'',password", "admin,''", "NULL,password", "admin,NULL"},
      nullValues = "NULL",
      emptyValue = "")
  void 필수값이_없으면_400이다(String loginId, String password) throws Exception {
    login(loginId, password)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"));
  }

  @Test
  void 로그아웃하면_쿠키를_만료시키고_이전_토큰은_거절하며_바로_다시_로그인할_수_있다() throws Exception {
    Long operatorId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    String loginId = saveOperator(operatorId);
    Session first = loginOperator(operatorId, loginId);
    Session otherDevice = loginOperator(operatorId, loginId);

    MockHttpServletResponse response =
        logout(first).andExpect(status().isNoContent()).andReturn().getResponse();

    assertCookie(response.getCookie("operator_token"), true, 0);
    assertCookie(response.getCookie("OPERATOR-XSRF-TOKEN"), false, 0);
    logout(first).andExpect(status().isUnauthorized());
    logout(otherDevice).andExpect(status().isUnauthorized());
    // 같은 초에 다시 로그인해도 새 토큰은 유효해야 한다(시각이 아니라 버전으로 비교).
    logout(loginOperator(operatorId, loginId)).andExpect(status().isNoContent());
  }

  @Test
  void 비활성으로_바꾸면_이미_발급된_토큰도_401이다() throws Exception {
    Long operatorId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    Session session = loginOperator(operatorId, saveOperator(operatorId));

    jdbcTemplate.update(
        "update operators set status = 'DISABLED' where operator_id = ?", operatorId);

    logout(session).andExpect(status().isUnauthorized());
  }

  @Test
  void 로그아웃도_CSRF_쿠키와_헤더가_같아야_한다() throws Exception {
    Long operatorId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    Session session = loginOperator(operatorId, saveOperator(operatorId));

    mockMvc
        .perform(
            post("/api/v1/admin/auth/logout")
                .cookie(session.token(), session.csrf())
                .header("X-CSRF-TOKEN", "다른-값"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("COMMON_007_CSRF_TOKEN_INVALID"));

    logout(session).andExpect(status().isNoContent());
  }

  private String failFiveTimesThenLocked(String loginId, String password) throws Exception {
    String body = null;
    for (int i = 0; i < 5; i++) {
      body =
          login(loginId, password)
              .andExpect(status().isUnauthorized())
              .andExpect(jsonPath("$.error.code").value("AUTH_001_INVALID_CREDENTIALS"))
              .andReturn()
              .getResponse()
              .getContentAsString();
    }
    login(loginId, password)
        .andExpect(status().isLocked())
        .andExpect(jsonPath("$.error.code").value("AUTH_002_ACCOUNT_LOCKED"));
    return objectMapper.readTree(body).get("error").toString();
  }

  private ResultActions login(String loginId, String password) throws Exception {
    return mockMvc.perform(
        post("/api/v1/admin/auth/login")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json(new OperatorLoginRequest(loginId, password))));
  }

  private ResultActions logout(Session session) throws Exception {
    return mockMvc.perform(withSession(post("/api/v1/admin/auth/logout"), session));
  }

  private static void assertCookie(Cookie cookie, boolean httpOnly, int maxAge) {
    assertThat(cookie).isNotNull();
    assertThat(cookie.isHttpOnly()).isEqualTo(httpOnly);
    assertThat(cookie.getSecure()).isTrue();
    assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    assertThat(cookie.getPath()).isEqualTo("/");
    assertThat(cookie.getMaxAge()).isEqualTo(maxAge);
  }
}
