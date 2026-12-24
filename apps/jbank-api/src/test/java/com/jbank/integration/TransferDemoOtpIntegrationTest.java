package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.transfer.dto.OtpVerificationRequest;
import com.jbank.transfer.dto.TransferRequest;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 데모 설정을 켰을 때 인증번호가 처음 인증 대기 응답에만 있고, DEBUG 로그에도 남지 않는지 확인한다(REQ-11·12). */
@TestPropertySource(
    properties = {
      "jbank.transfer.otp.demo-expose=true",
      "logging.level.com.jbank=TRACE",
      "logging.level.org.springframework.web=TRACE",
      "logging.level.org.springframework.security=DEBUG",
      "logging.level.org.redisson=DEBUG"
    })
@ExtendWith(OutputCaptureExtension.class)
class TransferDemoOtpIntegrationTest extends AbstractRoleIntegrationTest {

  private Account from;
  private Account to;
  private Session session;

  @BeforeEach
  void setUp() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    from = saveAccount(customer.getCustomerId(), "30000000.00");
    to = saveAccount(customer.getCustomerId(), "0.00");
    session = loginCustomer(customer);
  }

  @Test
  void 처음_인증_대기_응답에만_번호가_있고_그_번호로_이체를_끝낸다(CapturedOutput output) throws Exception {
    String key = UUID.randomUUID().toString();

    JsonNode pending = send(transfer("11000000", key), 202);
    String code = pending.path("demoOtpCode").asText();
    String transactionId = pending.path("transactionId").asText();
    assertThat(code).matches("\\d{6}");

    // 같은 키로 다시 보내면 번호를 다시 알려주지 않는다.
    JsonNode replayed = send(transfer("11000000", key), 202);
    assertThat(replayed.path("transactionId").asText()).isEqualTo(transactionId);
    assertThat(replayed.has("demoOtpCode")).isFalse();

    JsonNode verified =
        send(
            json(
                post("/api/v1/transfers/" + transactionId + "/otp-verifications"),
                new OtpVerificationRequest(code)),
            200);
    assertThat(verified.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(verified.has("demoOtpCode")).isFalse();

    // 요청·응답 본문을 남기는 수준까지 로그를 켰는지 먼저 확인해야 아래 '없음'이 의미가 있다.
    assertThat(output.getAll())
        .contains("OTP 발급: transactionId=" + transactionId)
        .contains("OtpVerificationRequest[otpCode=***]")
        .contains("demoOtpCode=***");
    assertThat(linesWithNumber(output, code)).isEmpty();
  }

  @Test
  void 운영자_로그인_비밀번호와_위조방지_토큰은_본문_로그에_남지_않는다(CapturedOutput output) throws Exception {
    Session operator = loginOperator(9_999L, saveOperator(9_999L));

    // 본문 로그가 실제로 찍혔는지 먼저 확인해야 아래 '없음'이 의미가 있다.
    assertThat(output.getAll())
        .contains("OperatorLoginRequest[loginId=")
        .contains("OperatorLoginResponse[operatorId=9999");
    assertThat(output.getAll().lines().filter(line -> line.contains("OperatorLogin")))
        .isNotEmpty()
        .noneMatch(line -> line.contains(PASSWORD))
        .noneMatch(line -> line.contains(operator.csrf().getValue()));
  }

  @Test
  void 즉시_완료되는_이체에는_번호가_없다() throws Exception {
    JsonNode completed = send(transfer("10000000", UUID.randomUUID().toString()), 201);

    assertThat(completed.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(completed.has("demoOtpCode")).isFalse();
  }

  /** 시각·해시처럼 더 긴 숫자·문자열의 일부로 우연히 겹친 경우는 빼고, 번호가 홀로 나타난 줄을 찾는다. */
  private static java.util.List<String> linesWithNumber(CapturedOutput output, String code) {
    java.util.regex.Pattern alone =
        java.util.regex.Pattern.compile("(?<![0-9A-Za-z.])" + code + "(?![0-9A-Za-z])");
    return output.getAll().lines().filter(line -> alone.matcher(line).find()).toList();
  }

  private MockHttpServletRequestBuilder transfer(String amount, String key) throws Exception {
    return json(
            post("/api/v1/transfers"),
            new TransferRequest(
                from.getAccountNumber(), to.getAccountNumber(), new BigDecimal(amount), null))
        .header("Idempotency-Key", key);
  }

  private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, Object body)
      throws Exception {
    return request.contentType(MediaType.APPLICATION_JSON).content(json(body));
  }

  private JsonNode send(MockHttpServletRequestBuilder request, int expected) throws Exception {
    String body =
        mockMvc
            .perform(withSession(request, session))
            .andExpect(status().is(expected))
            .andReturn()
            .getResponse()
            .getContentAsString();
    return objectMapper.readTree(body).path("data");
  }
}
