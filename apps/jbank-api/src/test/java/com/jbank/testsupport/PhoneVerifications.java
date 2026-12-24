package com.jbank.testsupport;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 가입 테스트용 휴대폰 인증. 데모 설정(DEMO_EXPOSE)을 켠 컨텍스트에서만 쓸 수 있다. 같은 번호는 30초에 한 번만 받을 수 있다. */
public final class PhoneVerifications {

  public static final String DEMO_EXPOSE = "jbank.signup.phone-verification.demo-expose=true";

  private PhoneVerifications() {}

  /** 실제 API로 발급하고 확인까지 마친 인증 ID. */
  public static UUID verified(MockMvc mockMvc, ObjectMapper objectMapper, String phone)
      throws Exception {
    byte[] body =
        mockMvc
            .perform(
                post("/api/v1/customers/phone-verifications")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(Map.of("phone", phone))))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    JsonNode data = objectMapper.readTree(body).at("/data");
    String id = data.get("verificationId").asText();
    mockMvc
        .perform(
            post("/api/v1/customers/phone-verifications/" + id + "/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("otpCode", data.get("demoOtpCode").asText()))))
        .andExpect(status().isOk());
    return UUID.fromString(id);
  }
}
