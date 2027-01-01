package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.testsupport.Race;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 운영자 추가·역할·중지·비밀번호(REQ-02·03·04). */
@ExtendWith(OutputCaptureExtension.class)
class OperatorManagementIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String OPERATORS = "/api/v1/admin/operators";
  private static final String ME = "/api/v1/admin/me";
  private static final String TEMPORARY = "Temporary-pass-1";
  private static final String CHANGED = "Changed-pass-1234";

  private Session admin;

  @BeforeEach
  void setUp() throws Exception {
    admin = operator(OperatorRole.ADMIN);
  }

  @Test
  void 추가된_운영자는_비밀번호를_바꾼_뒤에만_일할_수_있다(CapturedOutput output) throws Exception {
    String loginId = newLoginId();
    JsonNode created = ok(admin, create(loginId, "PROCESSOR", TEMPORARY));
    assertThat(created.path("passwordChangeRequired").asBoolean()).isTrue();
    assertThat(created.toString()).doesNotContain(TEMPORARY);
    Long id = created.path("operatorId").asLong();

    Session temporary = login(id, loginId, TEMPORARY);
    assertThat(outcome(temporary, get("/api/v1/admin/audit-logs")))
        .isEqualTo("403 AUTH_007_PASSWORD_CHANGE_REQUIRED");
    assertThat(ok(temporary, get(ME)).path("passwordChangeRequired").asBoolean()).isTrue();

    MockHttpServletResponse changed = call(temporary, changePassword(TEMPORARY, CHANGED));
    assertThat(changed.getStatus()).isEqualTo(204);
    assertThat(changed.getCookie("operator_token").getMaxAge()).isZero();
    assertThat(outcome(temporary, get(ME))).isEqualTo("401 COMMON_002_UNAUTHORIZED");
    assertThat(loginStatus(loginId, TEMPORARY)).isEqualTo(401);

    Session session = login(id, loginId, CHANGED);
    ok(session, get("/api/v1/admin/audit-logs"));
    assertThat(changesOf(id))
        .containsExactly(
            admin.id() + " CREATED null PROCESSOR", id + " PASSWORD_CHANGED null null");
    assertThat(output.getAll()).doesNotContain(TEMPORARY).doesNotContain(CHANGED);
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from audit_log where detail::text like '%pass%'", Integer.class))
        .isZero();
  }

  @Test
  void 비밀번호_길이와_로그인ID와_역할을_확인한다() throws Exception {
    String max = "가".repeat(24); // 72바이트
    assertThat(outcome(admin, create(newLoginId(), "VIEWER", "12345678901"))).startsWith("400");
    assertThat(outcome(admin, create(newLoginId(), "VIEWER", "123456789012"))).isEqualTo("201");
    assertThat(outcome(admin, create(newLoginId(), "VIEWER", max))).isEqualTo("201");
    assertThat(outcome(admin, create(newLoginId(), "VIEWER", max + "a"))).startsWith("400");
    assertThat(outcome(admin, create(newLoginId(), "DEMO", TEMPORARY))).startsWith("400");
    assertThat(outcome(admin, create("a".repeat(51), "VIEWER", TEMPORARY))).startsWith("400");
    assertThat(outcome(admin, create(" ", "VIEWER", TEMPORARY))).startsWith("400");

    String loginId = newLoginId();
    List<String> results =
        Race.run(
            List.<Callable<String>>of(
                () -> outcome(admin, create(loginId, "VIEWER", TEMPORARY)),
                () -> outcome(admin, create(loginId, "VIEWER", TEMPORARY))));
    assertThat(results).containsExactlyInAnyOrder("201", "409 ACC_011_DUPLICATE_LOGIN_ID");
  }

  @Test
  void 자기_계정과_체험_계정은_바꿀_수_없다() throws Exception {
    Session demo = operator(OperatorRole.DEMO);
    for (MockHttpServletRequestBuilder request :
        List.of(role(admin.id(), "VIEWER"), status(admin.id(), "DISABLED"), reset(admin.id()))) {
      assertThat(outcome(admin, request)).isEqualTo("409 COMMON_005_CONFLICT");
    }
    for (MockHttpServletRequestBuilder request :
        List.of(role(demo.id(), "ADMIN"), status(demo.id(), "DISABLED"), reset(demo.id()))) {
      assertThat(outcome(admin, request)).isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
    assertThat(outcome(admin, role(0L, "VIEWER"))).isEqualTo("404 COMMON_004_NOT_FOUND");
    assertThat(changesOf(admin.id())).isEmpty();
  }

  @Test
  void 중지하면_바로_막히고_재개해도_이전_토큰은_되살아나지_않는다() throws Exception {
    Session target = operator(OperatorRole.PROCESSOR);
    String loginId = loginIdOf(target.id());

    assertThat(outcome(admin, status(target.id(), "DISABLED"))).isEqualTo("200");
    assertThat(outcome(target, get(ME))).isEqualTo("401 COMMON_002_UNAUTHORIZED");
    assertThat(loginStatus(loginId, PASSWORD)).isEqualTo(401);
    assertThat(outcome(admin, status(target.id(), "DISABLED")))
        .isEqualTo("409 COMMON_005_CONFLICT");

    assertThat(outcome(admin, status(target.id(), "ACTIVE"))).isEqualTo("200");
    assertThat(outcome(target, get(ME))).isEqualTo("401 COMMON_002_UNAUTHORIZED");
    assertThat(loginStatus(loginId, PASSWORD)).isEqualTo(200);

    assertThat(outcome(admin, role(target.id(), "VIEWER"))).isEqualTo("200");
    assertThat(changesOf(target.id()))
        .containsExactly(
            admin.id() + " DISABLED null null",
            admin.id() + " ENABLED null null",
            admin.id() + " ROLE PROCESSOR VIEWER");
  }

  @Test
  void 두_관리자가_서로를_동시에_내려도_한_명은_남는다() throws Exception {
    // 다른 시험이 만든 관리자가 남아 있으면 결과를 볼 수 없다. 이 시험 동안만 중지한다.
    List<Long> others =
        jdbcTemplate.queryForList(
            "update operators set status = 'DISABLED' where role = 'ADMIN' and status = 'ACTIVE' returning operator_id",
            Long.class);
    try {
      for (int round = 0; round < 10; round++) {
        Session first = operator(OperatorRole.ADMIN);
        Session second = operator(OperatorRole.ADMIN);
        boolean disable = round % 2 == 0;

        List<String> results =
            Race.run(
                List.<Callable<String>>of(
                    () -> outcome(first, demote(second.id(), disable)),
                    () -> outcome(second, demote(first.id(), !disable))));

        // 진 쪽은 인증 단계에서 막히거나(401·403), 차례가 온 뒤 다시 확인해서 막힌다(403).
        assertThat(results).containsOnlyOnce("200");
        assertThat(
                jdbcTemplate.queryForObject(
                    "select count(*) from operators where role = 'ADMIN' and status = 'ACTIVE'",
                    Integer.class))
            .isEqualTo(1);
        jdbcTemplate.update("update operators set status = 'DISABLED' where role = 'ADMIN'");
      }
    } finally {
      others.forEach(
          id ->
              jdbcTemplate.update(
                  "update operators set status = 'ACTIVE' where operator_id = ?", id));
    }
  }

  @Test
  void 현재_비밀번호를_다섯_번_틀리면_잠기고_관리자가_초기화하면_풀린다() throws Exception {
    Session target = operator(OperatorRole.VIEWER);
    String loginId = loginIdOf(target.id());
    for (int i = 0; i < 5; i++) {
      assertThat(outcome(target, changePassword("wrong-password-1", CHANGED)))
          .isEqualTo("400 AUTH_008_CURRENT_PASSWORD_MISMATCH");
    }
    assertThat(outcome(target, changePassword(PASSWORD, CHANGED)))
        .isEqualTo("423 AUTH_002_ACCOUNT_LOCKED");
    assertThat(loginStatus(loginId, PASSWORD)).isEqualTo(423);

    assertThat(outcome(admin, reset(target.id()))).isEqualTo("204");
    assertThat(outcome(target, get(ME))).isEqualTo("401 COMMON_002_UNAUTHORIZED");
    Session again = login(target.id(), loginId, TEMPORARY);
    assertThat(outcome(again, get("/api/v1/admin/audit-logs")))
        .isEqualTo("403 AUTH_007_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  void 새_비밀번호는_길이를_지키고_지금과_달라야_한다() throws Exception {
    Session target = operator(OperatorRole.VIEWER);
    for (String password : List.of("12345678901", "가".repeat(25), PASSWORD)) {
      assertThat(outcome(target, changePassword(PASSWORD, password)))
          .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
    ok(target, get(ME));
  }

  private MockHttpServletRequestBuilder create(String loginId, String role, String password)
      throws Exception {
    return body(
        post(OPERATORS), Map.of("loginId", loginId, "role", role, "temporaryPassword", password));
  }

  private MockHttpServletRequestBuilder role(Long id, String role) throws Exception {
    return body(patch(OPERATORS + "/" + id + "/role"), Map.of("role", role));
  }

  private MockHttpServletRequestBuilder status(Long id, String status) throws Exception {
    return body(patch(OPERATORS + "/" + id + "/status"), Map.of("status", status));
  }

  private MockHttpServletRequestBuilder demote(Long id, boolean disable) throws Exception {
    return disable ? status(id, "DISABLED") : role(id, "PROCESSOR");
  }

  private MockHttpServletRequestBuilder reset(Long id) throws Exception {
    return body(
        post(OPERATORS + "/" + id + "/password-reset"), Map.of("temporaryPassword", TEMPORARY));
  }

  private MockHttpServletRequestBuilder changePassword(String current, String next)
      throws Exception {
    return body(post(ME + "/password"), Map.of("currentPassword", current, "newPassword", next));
  }

  private static String newLoginId() {
    return "new-" + UUID.randomUUID();
  }

  private String loginIdOf(Long id) {
    return jdbcTemplate.queryForObject(
        "select login_id from operators where operator_id = ?", String.class, id);
  }

  /** "행위자 무엇을 이전역할 새역할" 순서로 적은 이 운영자에 대한 변경 기록. */
  private List<String> changesOf(Long id) {
    return jdbcTemplate.queryForList(
        "select actor_id || ' ' || (detail->>'change') || ' ' || coalesce(detail->>'previousRole', 'null')"
            + " || ' ' || coalesce(detail->>'newRole', 'null') from audit_log"
            + " where event_type = 'OPERATOR_CHANGED' and target_id = ? order by log_id",
        String.class,
        id.toString());
  }

  private MockHttpServletResponse loginResponse(String loginId, String password) throws Exception {
    return mockMvc
        .perform(
            post("/api/v1/admin/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("loginId", loginId, "password", password))))
        .andReturn()
        .getResponse();
  }

  private int loginStatus(String loginId, String password) throws Exception {
    return loginResponse(loginId, password).getStatus();
  }

  private Session login(Long id, String loginId, String password) throws Exception {
    MockHttpServletResponse response = loginResponse(loginId, password);
    assertThat(response.getStatus()).isEqualTo(200);
    Cookie token = response.getCookie("operator_token");
    return new Session(id, token, null, response.getCookie("OPERATOR-XSRF-TOKEN"));
  }
}
