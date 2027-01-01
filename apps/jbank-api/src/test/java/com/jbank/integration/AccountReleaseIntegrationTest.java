package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import com.jbank.testsupport.LockWaits;
import com.jbank.testsupport.Race;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/** 정지 사유와 해제 승인(REQ-09·10·11). 시험마다 마지막에 불변식을 함께 확인한다. */
class AccountReleaseIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String CONFLICT = "409 COMMON_005_CONFLICT";

  @Autowired private TransactionTemplate transactionTemplate;

  private Session requester;
  private Session approver;
  private Session customer;
  private Account account;
  private long deadlocks;

  @BeforeEach
  void setUp() throws Exception {
    requester = operator(OperatorRole.PROCESSOR);
    approver = operator(OperatorRole.PROCESSOR);
    Customer owner = saveCustomer(KycGrade.GENERAL);
    customer = loginCustomer(owner);
    account = saveAccount(owner.getCustomerId(), "0");
    deadlocks = deadlocks();
  }

  @AfterEach
  void 불변식() {
    String id = account.getAccountId().toString();
    // 정상으로 돌아간 횟수 = 요청자와 승인자가 다른 승인 기록 수
    assertThat(
            count(
                "audit_log where event_type = 'ACCOUNT_STATUS_CHANGED' and target_id = ?"
                    + " and detail->>'newStatus' = 'ACTIVE' and detail->>'requestedBy' <> actor_id",
                id))
        .isEqualTo(
            count(
                "audit_log where event_type = 'ACCOUNT_STATUS_CHANGED' and target_id = ?"
                    + " and detail->>'newStatus' = 'ACTIVE'",
                id))
        .isEqualTo(
            count(
                "account_release_requests where account_id::text = ? and status = 'APPROVED'"
                    + " and decided_by <> requested_by",
                id));
    assertThat(
            count("account_release_requests where account_id::text = ? and status = 'PENDING'", id))
        .isLessThanOrEqualTo(1);
    // 기록을 차례로 따라가면 지금 상태가 나온다. 빠지거나 겹친 기록이 없다.
    String expected = "ACTIVE";
    for (Map<String, Object> change :
        jdbcTemplate.queryForList(
            "select detail->>'previousStatus' as before, detail->>'newStatus' as after from audit_log"
                + " where event_type = 'ACCOUNT_STATUS_CHANGED' and target_id = ? order by log_id",
            id)) {
      assertThat(change.get("before")).isEqualTo(expected);
      expected = (String) change.get("after");
    }
    assertThat(status()).isEqualTo(expected);
    assertThat(deadlocks()).isEqualTo(deadlocks);
  }

  @Test
  void 사유는_한_글자부터_200자까지이고_감사로그에_남는다() throws Exception {
    for (String reason : new String[] {null, "", "   ", "가".repeat(201)}) {
      assertThat(outcome(requester, changeStatus("SUSPENDED", reason)))
          .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    }
    assertThat(status()).isEqualTo("ACTIVE");
    assertThat(outcome(requester, changeStatus("SUSPENDED", "가"))).isEqualTo("200");
    assertThat(outcome(requester, changeStatus("DORMANT", "나".repeat(200)))).isEqualTo("200");
    assertThat(
            jdbcTemplate.queryForList(
                "select detail->>'reason' from audit_log where event_type = 'ACCOUNT_STATUS_CHANGED'"
                    + " and target_id = ? order by log_id",
                String.class,
                account.getAccountId().toString()))
        .containsExactly("가", "나".repeat(200));
  }

  @Test
  void 직접_되돌리거나_휴면을_거쳐_우회할_수_없다() throws Exception {
    assertThat(outcome(requester, changeStatus("ACTIVE", "그대로")))
        .isEqualTo("409 ACC_007_INVALID_STATUS_TRANSITION");
    assertThat(outcome(requester, requestRelease()))
        .isEqualTo("409 ACC_007_INVALID_STATUS_TRANSITION");
    suspend();
    assertThat(outcome(approver, changeStatus("ACTIVE", "해제")))
        .isEqualTo("409 ACC_015_RELEASE_APPROVAL_REQUIRED");
    assertThat(outcome(requester, changeStatus("DORMANT", "휴면"))).isEqualTo("200");
    assertThat(outcome(approver, changeStatus("ACTIVE", "해제")))
        .isEqualTo("409 ACC_015_RELEASE_APPROVAL_REQUIRED");
    assertThat(outcome(approver, changeStatus("SUSPENDED", "정지")))
        .isEqualTo("409 ACC_007_INVALID_STATUS_TRANSITION");
    assertThat(status()).isEqualTo("DORMANT");
  }

  @Test
  void 다른_운영자가_승인해야_정상이_된다() throws Exception {
    suspend();
    for (String reason : List.of("", " ", "가".repeat(201))) {
      assertThat(outcome(requester, requestRelease(reason))).startsWith("400");
    }
    String id = pending();
    assertThat(outcome(approver, requestRelease())).isEqualTo(CONFLICT);
    assertThat(outcome(requester, approve(id))).isEqualTo("403 ACC_016_SELF_APPROVAL_NOT_ALLOWED");
    assertThat(outcome(approver, cancel(id))).isEqualTo("403 COMMON_003_FORBIDDEN");
    assertThat(status()).isEqualTo("SUSPENDED");

    JsonNode approved = ok(approver, approve(id));
    assertThat(approved.path("status").asText()).isEqualTo("APPROVED");
    assertThat(approved.path("decidedBy").asText()).isEqualTo(approver.id().toString());
    assertThat(approved.path("accountStatus").asText()).isEqualTo("ACTIVE");
    assertThat(outcome(approver, approve(id))).isEqualTo(CONFLICT);
    assertThat(
            ok(approver, get("/api/v1/admin/accounts/" + account.getAccountId()))
                .at("/latestReleaseRequest/releaseRequestId")
                .asText())
        .isEqualTo(id);
    assertThat(events())
        .containsExactly(
            "ACCOUNT_STATUS_CHANGED OPERATOR",
            "RELEASE_REQUESTED OPERATOR",
            "ACCOUNT_STATUS_CHANGED OPERATOR");
  }

  @Test
  void 반려와_취소는_계좌를_그대로_두고_다시_요청할_수_있다() throws Exception {
    suspend();
    String rejected = pending();
    assertThat(outcome(approver, reject(rejected, " "))).startsWith("400");
    JsonNode result = ok(approver, reject(rejected, "근거 부족"));
    assertThat(result.path("status").asText()).isEqualTo("REJECTED");
    assertThat(result.path("decisionReason").asText()).isEqualTo("근거 부족");

    String cancelled = pending();
    assertThat(ok(requester, cancel(cancelled)).path("status").asText()).isEqualTo("CANCELLED");
    assertThat(outcome(approver, approve(cancelled))).isEqualTo(CONFLICT);
    pending();
    assertThat(status()).isEqualTo("SUSPENDED");
    assertThat(events())
        .containsExactly(
            "ACCOUNT_STATUS_CHANGED OPERATOR",
            "RELEASE_REQUESTED OPERATOR",
            "RELEASE_REJECTED OPERATOR",
            "RELEASE_REQUESTED OPERATOR",
            "RELEASE_CANCELLED OPERATOR",
            "RELEASE_REQUESTED OPERATOR");
    assertThat(outcome(approver, approve("0"))).isEqualTo("404 COMMON_004_NOT_FOUND");
  }

  @Test
  void 휴면으로_바꾸면_앞_요청이_닫히고_새로_요청할_수_있다() throws Exception {
    suspend();
    String old = pending();
    assertThat(outcome(approver, changeStatus("DORMANT", "장기 미사용"))).isEqualTo("200");
    assertThat(requestStatus(old)).isEqualTo("CANCELLED");
    assertThat(events()).endsWith("RELEASE_CANCELLED SYSTEM", "ACCOUNT_STATUS_CHANGED OPERATOR");
    assertThat(outcome(approver, approve(old))).isEqualTo(CONFLICT);

    assertThat(outcome(approver, approve(pending()))).isEqualTo("200");
    assertThat(status()).isEqualTo("ACTIVE");
  }

  @ParameterizedTest
  @CsvSource({"status = 'DISABLED'", "role = 'VIEWER'"})
  void 요청자가_자격을_잃었으면_승인은_409이고_닫힌_사실은_남는다(String change) throws Exception {
    suspend();
    String id = pending();
    jdbcTemplate.update(
        "update operators set " + change + " where operator_id = ?", requester.id());

    assertThat(outcome(approver, approve(id))).isEqualTo(CONFLICT);

    assertThat(requestStatus(id)).isEqualTo("CANCELLED");
    assertThat(events()).endsWith("RELEASE_CANCELLED SYSTEM");
    assertThat(status()).isEqualTo("SUSPENDED");
    requester = approver;
    pending();
  }

  /** 앞 요청이 커밋하지 않은 채 락을 쥔 동안 뒤 요청이 기다리게 하고, 하나만 성공하는지 본다. */
  @ParameterizedTest
  @CsvSource({
    "approve,approve,APPROVED",
    "approve,reject,APPROVED",
    "reject,approve,REJECTED",
    "approve,cancel,APPROVED",
    "cancel,approve,CANCELLED"
  })
  void 같은_요청을_겹쳐_처리하면_먼저_잡은_쪽만_성공한다(String first, String second, String expected) throws Exception {
    suspend();
    String id = pending();
    Session other = operator(OperatorRole.ADMIN);

    var outcome = overlap(decision(first, approver, id), decision(second, other, id));

    assertThat(outcome.first()).isEqualTo("200");
    assertThat(outcome.second()).isEqualTo(CONFLICT);
    assertThat(requestStatus(id)).isEqualTo(expected);
  }

  @Test
  void 해제를_동시에_요청하면_하나만_남는다() throws Exception {
    suspend();
    var outcome =
        overlap(
            () -> send(requester, () -> requestRelease()),
            () -> send(approver, () -> requestRelease()));
    assertThat(outcome.first()).isEqualTo("201");
    assertThat(outcome.second()).isEqualTo(CONFLICT);
  }

  @ParameterizedTest
  @CsvSource({"close,CLOSED", "dormant,DORMANT"})
  void 승인과_해지_휴면이_겹치면_차례로_처리한_결과와_같다(String action, String finalStatus) throws Exception {
    Supplier<String> change =
        action.equals("close")
            ? () -> send(customer, () -> delete("/api/v1/accounts/" + account.getAccountId()))
            : () -> send(requester, () -> changeStatus("DORMANT", "장기 미사용"));

    suspend();
    String id = pending();
    var approveFirst = overlap(decision("approve", approver, id), change);
    assertThat(approveFirst.first()).isEqualTo("200");
    assertThat(approveFirst.second()).isEqualTo("200");
    assertThat(status()).isEqualTo(finalStatus);
    불변식();

    account = saveAccount(customer.id(), "0");
    suspend();
    String next = pending();
    var changeFirst = overlap(change, decision("approve", approver, next));
    assertThat(changeFirst.first()).isEqualTo("200");
    assertThat(changeFirst.second()).isEqualTo(CONFLICT);
    assertThat(status()).isEqualTo(finalStatus);
    assertThat(requestStatus(next)).isEqualTo("CANCELLED");
  }

  @Test
  void 여러_동작을_한꺼번에_보내도_불변식이_지켜진다() throws Exception {
    for (int round = 0; round < 10; round++) {
      account = saveAccount(customer.id(), "0");
      suspend();
      String id = pending();
      List<String> results =
          Race.run(
              List.<Callable<String>>of(
                  () -> outcome(approver, approve(id)),
                  () -> outcome(approver, reject(id, "반려")),
                  () -> outcome(requester, cancel(id)),
                  () -> outcome(requester, changeStatus("DORMANT", "휴면")),
                  () -> outcome(approver, requestRelease())));
      assertThat(results).allMatch(result -> result.matches("20[01]|409 .*"));
      assertThat(results.subList(0, 3)).filteredOn("200"::equals).hasSizeLessThanOrEqualTo(1);
      불변식();
    }
  }

  @Test
  void 목록은_상태로_거르고_받는_사이_생긴_요청에_밀리지_않는다() throws Exception {
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      account = saveAccount(customer.id(), "0");
      suspend();
      expected.add(0, pending());
    }
    JsonNode first = ok(approver, list().param("status", "PENDING").param("size", "2"));
    account = saveAccount(customer.id(), "0");
    suspend();
    pending();
    JsonNode second =
        ok(
            approver,
            list()
                .param("status", "PENDING")
                .param("size", "1")
                .param("cursor", first.path("nextCursor").asText()));

    List<String> received =
        new ArrayList<>(first.path("content").findValuesAsText("releaseRequestId"));
    received.addAll(second.path("content").findValuesAsText("releaseRequestId"));
    assertThat(received).isEqualTo(expected);
    assertThat(first.at("/content/0/accountNumber").asText()).isNotBlank();
    assertThat(
            count(
                "audit_log where event_type = 'PERSONAL_DATA_VIEWED' and target_id = 'RELEASE_REQUESTS' and actor_id = ?",
                approver.id().toString()))
        .isEqualTo(2);
    assertThat(outcome(approver, list().param("size", "101"))).startsWith("400");
    assertThat(outcome(approver, list().param("cursor", "!!"))).startsWith("400");
    assertThat(outcome(approver, list().param("status", "NONE"))).startsWith("400");
  }

  @Test
  void DB도_본인_승인을_거부한다() throws Exception {
    suspend();
    String id = pending();
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "update account_release_requests set status = 'APPROVED', decided_at = now(), decided_by = requested_by"
                        + " where release_request_id = ?",
                    Long.valueOf(id)))
        .isInstanceOf(DataIntegrityViolationException.class);
  }

  private LockWaits.Outcome<String, String> overlap(Supplier<String> first, Supplier<String> second)
      throws Exception {
    return LockWaits.run(transactionTemplate, jdbcTemplate, first, second);
  }

  private Supplier<String> decision(String action, Session actor, String id) {
    return switch (action) {
      case "approve" -> () -> send(actor, () -> approve(id));
      case "reject" -> () -> send(actor, () -> reject(id, "근거 부족"));
      case "cancel" -> () -> send(requester, () -> cancel(id));
      default -> throw new IllegalArgumentException(action);
    };
  }

  private String send(Session session, Callable<MockHttpServletRequestBuilder> request) {
    try {
      return outcome(session, request.call());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private void suspend() throws Exception {
    assertThat(outcome(requester, changeStatus("SUSPENDED", "이상거래 의심"))).isEqualTo("200");
  }

  private String pending() throws Exception {
    return ok(requester, requestRelease()).path("releaseRequestId").asText();
  }

  private MockHttpServletRequestBuilder changeStatus(String target, String reason)
      throws Exception {
    Map<String, Object> request = new java.util.HashMap<>();
    request.put("targetStatus", target);
    request.put("reason", reason);
    return body(patch("/api/v1/accounts/" + account.getAccountId() + "/status"), request);
  }

  private MockHttpServletRequestBuilder requestRelease() throws Exception {
    return requestRelease("본인 확인 완료");
  }

  private MockHttpServletRequestBuilder requestRelease(String reason) throws Exception {
    return body(
        post("/api/v1/admin/accounts/" + account.getAccountId() + "/release-requests"),
        Map.of("reason", reason));
  }

  private static MockHttpServletRequestBuilder approve(String id) {
    return post("/api/v1/admin/release-requests/" + id + "/approve");
  }

  private static MockHttpServletRequestBuilder cancel(String id) {
    return post("/api/v1/admin/release-requests/" + id + "/cancel");
  }

  private MockHttpServletRequestBuilder reject(String id, String reason) throws Exception {
    return body(post("/api/v1/admin/release-requests/" + id + "/reject"), Map.of("reason", reason));
  }

  private static MockHttpServletRequestBuilder list() {
    return get("/api/v1/admin/release-requests");
  }

  private String status() {
    return jdbcTemplate.queryForObject(
        "select status from accounts where account_id = ?", String.class, account.getAccountId());
  }

  private String requestStatus(String id) {
    return jdbcTemplate.queryForObject(
        "select status from account_release_requests where release_request_id = ?",
        String.class,
        Long.valueOf(id));
  }

  private List<String> events() {
    return jdbcTemplate.queryForList(
        "select event_type || ' ' || actor_type from audit_log where target_type = 'ACCOUNT' and target_id = ?"
            + " and event_type <> 'PERSONAL_DATA_VIEWED' order by log_id",
        String.class,
        account.getAccountId().toString());
  }

  private long count(String from, String parameter) {
    return jdbcTemplate.queryForObject("select count(*) from " + from, Long.class, parameter);
  }

  private long deadlocks() {
    return jdbcTemplate.queryForObject(
        "select deadlocks from pg_stat_database where datname = current_database()", Long.class);
  }
}
