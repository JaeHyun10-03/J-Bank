package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 데모 설정을 켜지 않은 기본 상태에서는 가입 인증과 고액 예약의 응답에 인증번호가 없는지 확인한다. */
class DemoCodeHiddenIntegrationTest extends AbstractRoleIntegrationTest {

  @Test
  void 가입_인증_응답에_번호가_없다() throws Exception {
    JsonNode data =
        send(
            post("/api/v1/customers/phone-verifications")
                .content(json(Map.of("phone", "01055550001"))),
            201);

    assertThat(data.get("verificationId").asText()).isNotBlank();
    assertThat(data.has("demoOtpCode")).isFalse();
  }

  @Test
  void 고액_예약_응답에_번호가_없다() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Session session = loginCustomer(customer);
    String from = saveAccount(customer.getCustomerId(), "0.00").getAccountNumber();
    String to = saveAccount(customer.getCustomerId(), "0.00").getAccountNumber();

    JsonNode data =
        send(
            withSession(post("/api/v1/scheduled-transfers"), session)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(
                    json(
                        Map.of(
                            "fromAccountNumber",
                            from,
                            "toAccountNumber",
                            to,
                            "amount",
                            "10000000.01",
                            "repeatType",
                            "ONCE",
                            "startDate",
                            LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(2)))),
            202);

    assertThat(data.get("status").asText()).isEqualTo("PENDING_OTP");
    assertThat(data.has("demoOtpCode")).isFalse();
  }

  private JsonNode send(MockHttpServletRequestBuilder request, int status) throws Exception {
    MockHttpServletResponse response =
        mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andReturn().getResponse();
    assertThat(response.getStatus()).isEqualTo(status);
    return objectMapper.readTree(response.getContentAsByteArray()).get("data");
  }
}
