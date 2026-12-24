package com.jbank.transfer.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.auth.config.SecurityConfig;
import com.jbank.auth.jwt.JwtTokenProvider;
import com.jbank.global.config.JacksonConfig;
import com.jbank.global.response.PageResponse;
import com.jbank.testsupport.AuthPostProcessors;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.AccountTransactionResponse;
import com.jbank.transfer.dto.DepositRequest;
import com.jbank.transfer.dto.TransactionDirection;
import com.jbank.transfer.dto.TransactionSummaryResponse;
import com.jbank.transfer.service.DepositService;
import com.jbank.transfer.service.TransactionHistoryService;
import com.jbank.transfer.service.WithdrawalService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AccountTransactionController.class)
@Import({SecurityConfig.class, JacksonConfig.class, JwtTokenProvider.class})
@TestPropertySource(
    properties = "jbank.jwt.secret=test-secret-key-at-least-32-bytes-long-for-hs256")
class AccountTransactionControllerTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private DepositService depositService;
  @MockitoBean private WithdrawalService withdrawalService;
  @MockitoBean private TransactionHistoryService transactionHistoryService;

  @Test
  void 유효한_요청이면_201과_입금결과를_반환한다() throws Exception {
    given(depositService.deposit(eq(1L), any(), eq("11111111-1111-4111-8111-111111111111"), eq(1L)))
        .willReturn(
            new AccountTransactionResponse(
                "10",
                "1",
                TransactionType.DEPOSIT,
                new BigDecimal("100000.00"),
                new BigDecimal("150000.00"),
                OffsetDateTime.now()));

    mockMvc
        .perform(
            post("/api/v1/accounts/1/deposit")
                .header("Idempotency-Key", "11111111-1111-4111-8111-111111111111")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new DepositRequest(new BigDecimal("100000.00"), "INTERNET_BANKING")))
                .with(AuthPostProcessors.asCustomer(1L))
                .with(AuthPostProcessors.csrf()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.transactionId").value("10"))
        .andExpect(jsonPath("$.data.balanceAfter").value("150000.00"));
  }

  @Test
  void 출금_유효한_요청이면_201과_출금결과를_반환한다() throws Exception {
    given(
            withdrawalService.withdraw(
                eq(1L), any(), eq("33333333-3333-4333-8333-333333333333"), eq(1L)))
        .willReturn(
            new AccountTransactionResponse(
                "11",
                "1",
                TransactionType.WITHDRAWAL,
                new BigDecimal("50000.00"),
                new BigDecimal("50000.00"),
                OffsetDateTime.now()));

    mockMvc
        .perform(
            post("/api/v1/accounts/1/withdraw")
                .header("Idempotency-Key", "33333333-3333-4333-8333-333333333333")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new DepositRequest(new BigDecimal("50000.00"), "INTERNET_BANKING")))
                .with(AuthPostProcessors.asCustomer(1L))
                .with(AuthPostProcessors.csrf()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.data.type").value("WITHDRAWAL"))
        .andExpect(jsonPath("$.data.balanceAfter").value("50000.00"));
  }

  @Test
  void 거래내역조회에_성공하면_200과_페이지결과를_반환한다() throws Exception {
    given(transactionHistoryService.getHistory(eq(1L), isNull(), isNull(), isNull(), any(), eq(1L)))
        .willReturn(
            new PageResponse<>(
                List.of(
                    new TransactionSummaryResponse(
                        "10",
                        TransactionType.DEPOSIT,
                        new BigDecimal("100000.00"),
                        TransactionStatus.COMPLETED,
                        null,
                        OffsetDateTime.now(),
                        OffsetDateTime.now(),
                        TransactionDirection.IN,
                        null,
                        null,
                        new BigDecimal("100000.00"))),
                0,
                20,
                1,
                1));

    mockMvc
        .perform(get("/api/v1/accounts/1/transactions").with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.data.totalElements").value(1))
        .andExpect(jsonPath("$.data.content[0].transactionId").value("10"))
        .andExpect(jsonPath("$.data.content[0].direction").value("IN"))
        .andExpect(jsonPath("$.data.content[0].balanceAfter").value("100000.00"));
  }

  @Test
  void Idempotency_Key_헤더가_없으면_400이다() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/accounts/1/deposit")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new DepositRequest(new BigDecimal("100000.00"), "INTERNET_BANKING")))
                .with(AuthPostProcessors.asCustomer(1L))
                .with(AuthPostProcessors.csrf()))
        .andExpect(status().isBadRequest());
  }

  @Test
  void 금액이_0이하이면_400이다() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/accounts/1/deposit")
                .header("Idempotency-Key", "22222222-2222-4222-8222-222222222222")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        new DepositRequest(BigDecimal.ZERO, "INTERNET_BANKING")))
                .with(AuthPostProcessors.asCustomer(1L))
                .with(AuthPostProcessors.csrf()))
        .andExpect(status().isBadRequest());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "{", "{\"amount\":\"SECRET-INPUT\",\"channel\":\"INTERNET_BANKING\"}", "[]"})
  void 해석할_수_없는_본문은_400이고_입력값을_되돌려주지_않는다(String body) throws Exception {
    mockMvc
        .perform(
            post("/api/v1/accounts/1/deposit")
                .header("Idempotency-Key", "22222222-2222-4222-8222-222222222222")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(AuthPostProcessors.asCustomer(1L))
                .with(AuthPostProcessors.csrf()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"))
        .andExpect(content().string(not(containsString("SECRET-INPUT"))));

    then(depositService).shouldHaveNoInteractions();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/api/v1/accounts/abc/transactions",
        "/api/v1/accounts/1/transactions?type=UNKNOWN",
        "/api/v1/accounts/1/transactions?from=2027-02-30T00:00:00Z"
      })
  void 경로와_쿼리의_형식이_틀리면_400이다(String url) throws Exception {
    mockMvc
        .perform(get(url).with(AuthPostProcessors.asCustomer(1L)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.error.code").value("COMMON_001_VALIDATION_FAILED"));

    then(transactionHistoryService).shouldHaveNoInteractions();
  }
}
