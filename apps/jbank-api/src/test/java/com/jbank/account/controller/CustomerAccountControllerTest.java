package com.jbank.account.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.dto.CustomerAccountSummaryResponse;
import com.jbank.account.service.AccountService;
import com.jbank.auth.config.SecurityConfig;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.global.response.PageResponse;
import com.jbank.testsupport.AuthPostProcessors;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CustomerAccountController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class})
@TestPropertySource(
    properties = "jbank.jwt.secret=test-secret-key-at-least-32-bytes-long-for-hs256")
class CustomerAccountControllerTest {

  @Autowired private MockMvc mockMvc;

  @MockitoBean private AccountService accountService;

  @Test
  void 고객의_계좌목록을_조회하면_200과_페이지응답을_반환한다() throws Exception {
    // given
    CustomerAccountSummaryResponse summary =
        new CustomerAccountSummaryResponse(
            "1",
            "110-000001-4",
            "1",
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            OffsetDateTime.now(),
            null,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            OffsetDateTime.now());
    given(accountService.listByCustomer(eq(1L), isNull(), any()))
        .willReturn(new PageResponse<>(List.of(summary), 0, 20, 1, 1));

    // when & then
    mockMvc
        .perform(get("/api/v1/customers/1/accounts").with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.content[0].accountNumber").value("110-000001-4"))
        .andExpect(jsonPath("$.data.totalElements").value(1));
  }

  @Test
  void 다른_고객의_계좌목록을_조회하면_403이다() throws Exception {
    mockMvc
        .perform(get("/api/v1/customers/1/accounts").with(AuthPostProcessors.asCustomer(2L)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.error.code").value("COMMON_003_FORBIDDEN"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "status=ACTIVE,SUSPENDED,DORMANT",
        "status=ACTIVE&status=SUSPENDED&status=DORMANT"
      })
  void 상태를_여러_개_주면_모두_서비스에_전달한다(String query) throws Exception {
    givenEmptyPage();

    mockMvc
        .perform(
            get("/api/v1/customers/1/accounts?" + query).with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isOk());

    then(accountService)
        .should()
        .listByCustomer(
            eq(1L),
            eq(List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.DORMANT)),
            any());
  }

  @Test
  void 상태를_하나만_주면_그_상태만_전달한다() throws Exception {
    givenEmptyPage();

    mockMvc
        .perform(
            get("/api/v1/customers/1/accounts?status=ACTIVE")
                .with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isOk());

    then(accountService).should().listByCustomer(eq(1L), eq(List.of(AccountStatus.ACTIVE)), any());
  }

  @Test
  void 상태가_빈_값이면_필터_없이_조회한다() throws Exception {
    givenEmptyPage();

    mockMvc
        .perform(
            get("/api/v1/customers/1/accounts?status=").with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isOk());

    // 서비스는 빈 목록을 전체 조회로 다룬다(AccountServiceIntegrationTest).
    then(accountService).should().listByCustomer(eq(1L), eq(List.of()), any());
  }

  // API 설계 문서 2.7절은 400을 요구하지만 쿼리 형식 오류 전용 처리기가 아직 없어 500이다. 상태 필터를
  // 목록으로 바꾸면서 응답이 달라지지 않았는지만 확인한다.
  @Test
  void 없는_상태를_주면_기존과_같은_오류로_응답한다() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/customers/1/accounts?status=UNKNOWN")
                .with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.error.code").value("COMMON_006_INTERNAL_ERROR"));

    then(accountService).shouldHaveNoInteractions();
  }

  @Test
  void 인증이_없으면_401이다() throws Exception {
    mockMvc.perform(get("/api/v1/customers/1/accounts")).andExpect(status().isUnauthorized());

    then(accountService).shouldHaveNoInteractions();
  }

  private void givenEmptyPage() {
    given(accountService.listByCustomer(eq(1L), any(), any()))
        .willReturn(new PageResponse<>(List.of(), 0, 20, 0, 0));
  }
}
