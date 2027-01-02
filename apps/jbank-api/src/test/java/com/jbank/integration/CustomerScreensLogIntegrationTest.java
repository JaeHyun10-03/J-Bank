package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.scheduled.service.ScheduledTransferRunner;
import com.jbank.testsupport.PhoneVerifications;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

/** 웹 로그를 TRACE로 켜고 가입 인증·예금주·최근 계좌·거래내역·예약이체를 실행해 이름·계좌번호·휴대폰번호·인증번호가 남지 않는지 확인한다(SEC-05). */
@TestPropertySource(
    properties = {PhoneVerifications.DEMO_EXPOSE, "logging.level.org.springframework.web=TRACE"})
@ExtendWith(OutputCaptureExtension.class)
class CustomerScreensLogIntegrationTest extends AbstractScheduledTransferTest {

  private static final String PHONE = "01098761234";

  @Autowired private ScheduledTransferRunner runner;

  @Test
  void 새_요청과_응답의_민감한_값이_웹_TRACE_로그에_남지_않는다(CapturedOutput output) throws Exception {
    fund(from, "20000000");
    int start = output.getAll().length();

    String verifications = "/api/v1/customers/phone-verifications";
    JsonNode verification =
        data(ok(send(post(verifications).content(json(Map.of("phone", PHONE))))));
    String signupCode = verification.get("demoOtpCode").asText();
    ok(
        send(
            post(verifications + "/" + verification.get("verificationId").asText() + "/confirm")
                .content(json(Map.of("otpCode", signupCode)))));

    ok(
        send(
            post("/api/v1/transfers/recipient-lookups")
                .content(json(Map.of("accountNumber", to.getAccountNumber())))));
    ok(
        send(
            post("/api/v1/transfers")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .content(
                    json(
                        Map.of(
                            "fromAccountNumber", from.getAccountNumber(),
                            "toAccountNumber", to.getAccountNumber(),
                            "amount", "1000")))));
    ok(send(get("/api/v1/transfers/recent-recipients")));
    ok(send(get("/api/v1/accounts/" + from.getAccountId() + "/transactions")));

    JsonNode pending = data(ok(register(once("10000001", "2027-03-03"))));
    String scheduledCode = pending.get("demoOtpCode").asText();
    long id = pending.get("scheduledTransferId").asLong();
    // 검증 실패도 본문을 먼저 로그로 남긴다.
    assertThat(register(once("0", "2027-03-03")).getStatus()).isEqualTo(400);
    assertThat(verifyOtp(id, wrong(scheduledCode)).getStatus()).isEqualTo(400);
    ok(verifyOtp(id, scheduledCode));
    clock.setKst("2027-03-03T09:00");
    runner.runDue();
    ok(send(get(PATH)));
    ok(send(get(PATH + "/" + id)));
    ok(send(get(PATH + "/" + id + "/runs")));

    String log = output.getAll().substring(start);
    SoftAssertions softly = new SoftAssertions();
    // 본문·응답 로그가 실제로 찍혔는지 확인해야 아래 '없음'이 의미가 있다.
    for (String logged :
        List.of(
            "to [ScheduledTransferRequest[",
            "to [OtpVerificationRequest[",
            "to [RecipientLookupRequest[",
            "data=ScheduledTransferResponse[",
            "data=RecipientResponse[")) {
      softly.assertThat(log).as("찍혀야 하는 로그").contains(logged);
    }
    Map<String, String> secrets = new LinkedHashMap<>();
    secrets.put("이름", "정민성");
    secrets.put("보내는 계좌번호", from.getAccountNumber());
    secrets.put("받는 계좌번호", to.getAccountNumber());
    secrets.put("휴대폰번호", PHONE);
    secrets.put("가입 인증번호", signupCode);
    secrets.put("예약 인증번호", scheduledCode);
    secrets.put(
        "실행용 거래 키",
        jdbcTemplate.queryForObject(
            "select transaction_key from scheduled_transfer_runs where scheduled_transfer_id = ?",
            String.class,
            id));
    secrets.forEach(
        (name, value) ->
            // 6자리 숫자는 시각·ID의 일부와 우연히 같을 수 있어 앞뒤가 숫자가 아닌 것만 본다.
            softly
                .assertThat(log.split("(?<![0-9])" + Pattern.quote(value) + "(?![0-9])"))
                .as(name)
                .hasSize(1));
    softly.assertAll();
  }

  private static MockHttpServletResponse ok(MockHttpServletResponse response) throws Exception {
    assertThat(response.getStatus()).as(response.getContentAsString()).isBetween(200, 299);
    return response;
  }
}
