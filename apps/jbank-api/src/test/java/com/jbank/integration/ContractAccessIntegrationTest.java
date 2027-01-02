package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jbank.account.domain.Account;
import com.jbank.customer.domain.KycGrade;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 계약의 지급 경로마다 역할별 접근 결과(REQ-17). 거절된 요청은 아무것도 바꾸지 않는다. */
class ContractAccessIntegrationTest extends AbstractContractTest {

  enum Route {
    QUOTE,
    TERMINATE,
    RECEIVE_UNPAID
  }

  @ParameterizedTest
  @EnumSource(Route.class)
  void 로그인한_본인만_쓸_수_있다(Route route) throws Exception {
    Long contractId = saveContract(account, "1000000");
    if (route == Route.RECEIVE_UNPAID) {
      jdbcTemplate.update(
          "update product_contracts set status = 'MATURED' where contract_id = ?", contractId);
    }
    Session operator = loginOperatorWithSameIdAs(customer);
    Session stranger = loginCustomer(saveCustomer(KycGrade.GENERAL));
    Cookie csrf = session.csrf();
    List<String> before = state();

    // 쿠키가 없거나, 만료됐거나, 번호가 같은 운영자의 토큰이다. CSRF 값은 맞춰 인증 때문에 거절됨을 본다.
    for (Cookie[] cookies :
        Stream.of(
                new Cookie[] {csrf},
                new Cookie[] {csrf, new Cookie("access_token", expiredToken())},
                new Cookie[] {csrf, operator.token()},
                new Cookie[] {csrf, new Cookie("access_token", operator.token().getValue())})
            .toList()) {
      assertThat(
              mockMvc
                  .perform(
                      request(route, contractId)
                          .cookie(cookies)
                          .header("X-CSRF-TOKEN", csrf.getValue()))
                  .andReturn()
                  .getResponse()
                  .getStatus())
          .isEqualTo(401);
    }
    assertThat(send(request(route, contractId), stranger).code())
        .isEqualTo("404 COMMON_004_NOT_FOUND");
    assertThat(state()).isEqualTo(before);

    assertThat(send(request(route, contractId), session).code()).isEqualTo("200");
  }

  private MockHttpServletRequestBuilder request(Route route, Long contractId) {
    Account target = account;
    String path = "/api/v1/contracts/" + contractId;
    return switch (route) {
      case QUOTE -> get(path + "/termination");
      case TERMINATE ->
          post(path + "/termination")
              .header("Idempotency-Key", key())
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"expectedTotalAmount\":\"1008353\"}");
      case RECEIVE_UNPAID ->
          post(path + "/unpaid-payout")
              .header("Idempotency-Key", key())
              .contentType(MediaType.APPLICATION_JSON)
              .content("{\"accountNumber\":\"" + target.getAccountNumber() + "\"}");
    };
  }

  private String expiredToken() {
    Instant now = Instant.now();
    return Jwts.builder()
        .subject(customer.getCustomerId().toString())
        .issuedAt(Date.from(now.minusSeconds(7200)))
        .expiration(Date.from(now.minusSeconds(3600)))
        .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
        .compact();
  }
}
