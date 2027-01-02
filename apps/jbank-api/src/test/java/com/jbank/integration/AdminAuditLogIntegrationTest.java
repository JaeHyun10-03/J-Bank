package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 감사로그와 이상거래 목록의 검색 조건, 기간 제한, 이어 받기를 본다(REQ-15). */
class AdminAuditLogIntegrationTest extends AbstractRoleIntegrationTest {

  private static final String AUDIT = "/api/v1/admin/audit-logs";
  private static final String SUSPICIOUS = "/api/v1/admin/suspicious-transactions";

  private Session operator;
  private Customer customer;
  private String target;

  @BeforeEach
  void setUp() throws Exception {
    customer = saveCustomer(KycGrade.GENERAL);
    operator = loginOperatorWithSameIdAs(customer);
    target = UUID.randomUUID().toString();
  }

  @Test
  void 시각이_같은_기록도_빠짐과_중복_없이_이어_받고_사이에_들어온_행에_밀리지_않는다() throws Exception {
    OffsetDateTime at = OffsetDateTime.now().minusHours(1);
    List<Long> expected = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      expected.addFirst(saveLog("DEPOSIT_COMPLETED", at));
    }

    JsonNode first = ok(audit().param("size", "2"));
    saveLog("DEPOSIT_COMPLETED", OffsetDateTime.now());
    JsonNode second = ok(audit().param("size", "2").param("cursor", next(first)));
    JsonNode third = ok(audit().param("size", "2").param("cursor", next(second)));

    assertThat(
            Stream.of(first, second, third).flatMap(page -> ids(page, "logId").stream()).toList())
        .isEqualTo(expected.stream().map(String::valueOf).toList());
    assertThat(third.path("nextCursor").isNull()).isTrue();
  }

  @Test
  void 조건을_함께_쓰면_모두_만족하는_기록만_준다() throws Exception {
    OffsetDateTime at = OffsetDateTime.now().minusMinutes(5);
    Long wanted = saveLog("DEPOSIT_COMPLETED", at);
    saveLog("WITHDRAWAL_COMPLETED", at);

    assertThat(ids(ok(audit().param("eventType", "DEPOSIT_COMPLETED")), "logId"))
        .containsExactly(wanted.toString());
    assertThat(
            ids(
                ok(
                    get(AUDIT)
                        .param("actorType", "CUSTOMER")
                        .param("actorId", target)
                        .param("targetType", "TRANSACTION")
                        .param("requestId", wantedRequestId(wanted))),
                "logId"))
        .containsExactly(wanted.toString());
    assertThat(ids(ok(audit().param("actorType", "OPERATOR")), "logId")).isEmpty();
  }

  @Test
  void 기간은_생략하면_7일이고_92일까지만_된다() throws Exception {
    OffsetDateTime now = OffsetDateTime.now();
    Long recent = saveLog("DEPOSIT_COMPLETED", now.minusDays(6));
    Long old = saveLog("DEPOSIT_COMPLETED", now.minusDays(8));

    assertThat(ids(ok(audit()), "logId")).containsExactly(recent.toString());
    assertThat(
            ids(
                ok(audit().param("from", now.minusDays(92).toString()).param("to", now.toString())),
                "logId"))
        .containsExactly(recent.toString(), old.toString());

    badRequest(audit().param("from", now.minusDays(93).toString()).param("to", now.toString()));
    // 끝을 생략하면 지금까지로 본다. 시작만 아주 옛날로 넣어 제한을 피하지 못한다.
    badRequest(audit().param("from", now.minusDays(93).toString()));
    badRequest(audit().param("from", now.toString()).param("to", now.minusDays(1).toString()));
    badRequest(audit().param("from", now.plusDays(1).toString()));
  }

  @Test
  void 잘못된_커서와_크기는_400이다() throws Exception {
    for (String path : List.of(AUDIT, SUSPICIOUS)) {
      for (String cursor : List.of("없는값", "MTIz", "%%%", "bm90LWEtdGltZXwx")) {
        badRequest(get(path).param("cursor", cursor));
      }
      badRequest(get(path).param("size", "0"));
      badRequest(get(path).param("size", "101"));
      ok(get(path).param("size", "100"));
    }
  }

  @Test
  void 이상거래는_기간을_생략하면_전체이고_한_번에_탐지된_행도_이어_받는다() throws Exception {
    Account account = saveAccount(customer.getCustomerId(), "0.00");
    OffsetDateTime at = OffsetDateTime.parse("2001-03-01T00:00:00Z");
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      expected.addFirst(saveSuspicious(account, at).toString());
    }
    String from = at.minusDays(1).toString();
    String to = at.plusDays(1).toString();

    JsonNode first = ok(get(SUSPICIOUS).param("from", from).param("to", to).param("size", "2"));
    saveSuspicious(account, at.plusHours(1));
    JsonNode second =
        ok(
            get(SUSPICIOUS)
                .param("from", from)
                .param("to", to)
                .param("size", "2")
                .param("cursor", next(first)));

    assertThat(
            Stream.of(first, second)
                .flatMap(page -> ids(page, "suspiciousTransactionId").stream())
                .toList())
        .isEqualTo(expected);

    String last = null;
    List<String> all = new ArrayList<>();
    do {
      MockHttpServletRequestBuilder request = get(SUSPICIOUS).param("size", "100");
      JsonNode page = ok(last == null ? request : request.param("cursor", last));
      all.addAll(ids(page, "suspiciousTransactionId"));
      last = page.path("nextCursor").isNull() ? null : next(page);
    } while (last != null);
    assertThat(all).containsAll(expected);
    badRequest(get(SUSPICIOUS).param("from", to).param("to", from));
  }

  private MockHttpServletRequestBuilder audit() {
    return get(AUDIT).param("targetId", target);
  }

  private Long saveLog(String eventType, OffsetDateTime at) {
    return jdbcTemplate.queryForObject(
        "insert into audit_log (event_type, actor_type, actor_id, target_type, target_id, detail, occurred_at, request_id)"
            + " values (?, 'CUSTOMER', ?, 'TRANSACTION', ?, '{}', ?, ?) returning log_id",
        Long.class,
        eventType,
        target,
        target,
        at,
        UUID.randomUUID().toString());
  }

  private String wantedRequestId(Long logId) {
    return jdbcTemplate.queryForObject(
        "select request_id from audit_log where log_id = ?", String.class, logId);
  }

  private Long saveSuspicious(Account account, OffsetDateTime at) {
    Long transactionId =
        jdbcTemplate.queryForObject(
            "insert into transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status)"
                + " values ('TRANSFER', ?, ?, 6000000, ?, 'COMPLETED') returning transaction_id",
            Long.class,
            account.getAccountId(),
            account.getAccountId(),
            UUID.randomUUID().toString());
    return jdbcTemplate.queryForObject(
        "insert into suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at)"
            + " values (?, ?, 'SINGLE_TRANSACTION_THRESHOLD_EXCEEDED', 6000000, '단일 임계금액 초과', ?)"
            + " returning suspicious_transaction_id",
        Long.class,
        transactionId,
        account.getAccountId(),
        at);
  }

  private static List<String> ids(JsonNode page, String field) {
    return page.path("content").findValuesAsText(field);
  }

  private static String next(JsonNode page) {
    assertThat(page.path("nextCursor").isTextual()).isTrue();
    return page.path("nextCursor").asText();
  }

  private JsonNode ok(MockHttpServletRequestBuilder request) throws Exception {
    var response = mockMvc.perform(withSession(request, operator)).andReturn().getResponse();
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
    return objectMapper.readTree(response.getContentAsString()).path("data");
  }

  private void badRequest(MockHttpServletRequestBuilder request) throws Exception {
    var response = mockMvc.perform(withSession(request, operator)).andReturn().getResponse();
    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(400);
    assertThat(response.getContentAsString()).contains("COMMON_001_VALIDATION_FAILED");
  }
}
