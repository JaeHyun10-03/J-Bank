package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.jbank.account.domain.Account;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.KycGrade;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** 운영자의 고객 검색·상세·계좌·거래내역과 열람 기록(REQ-07·08·13·15). */
@ExtendWith(OutputCaptureExtension.class)
class AdminCustomerIntegrationTest extends AbstractAdminIntegrationTest {

  private static final String SEARCH = "/api/v1/admin/customers/search";
  private static final String RESIDENT_REG_NO = "900101-1234567";

  private Session operator;

  @BeforeEach
  void setUp() throws Exception {
    operator = operator(OperatorRole.VIEWER);
  }

  @Test
  void 고객번호와_로그인ID와_계좌번호는_정확히_일치할_때만_찾는다() throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Account account = saveAccount(customer.getCustomerId(), "1000");
    String id = customer.getCustomerId().toString();

    assertThat(ids(search("CUSTOMER_ID", id))).containsExactly(id);
    assertThat(ids(search("LOGIN_ID", customer.getLoginId()))).containsExactly(id);
    assertThat(ids(search("ACCOUNT_NUMBER", " " + account.getAccountNumber() + " ")))
        .containsExactly(id);

    String loginId = customer.getLoginId();
    assertThat(ids(search("LOGIN_ID", loginId.substring(0, loginId.length() - 1)))).isEmpty();
    assertThat(ids(search("ACCOUNT_NUMBER", "110-none"))).isEmpty();
    assertThat(ids(search("CUSTOMER_ID", "0"))).isEmpty();
    assertThat(outcome(operator, searchRequest("CUSTOMER_ID", "abc", null, null)))
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(outcome(operator, searchRequest(null, "abc", null, null)))
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
    assertThat(outcome(operator, searchRequest("PHONE", "010-1234-5678", null, null)))
        .startsWith("400");
  }

  @Test
  void 이름은_두_글자부터_앞부분으로_찾고_특수문자는_글자_그대로_본다() throws Exception {
    String mark = UUID.randomUUID().toString().substring(0, 8);
    String percent = named(mark + "%가");
    String plain = named(mark + "나가");
    String underscore = named(mark + "_다");
    String bang = named(mark + "!라");
    String quote = named(mark + "'마");

    assertThat(ids(search("NAME", mark))).containsExactly(quote, bang, underscore, plain, percent);
    assertThat(ids(search("NAME", mark + "%"))).containsExactly(percent);
    assertThat(ids(search("NAME", mark + "_"))).containsExactly(underscore);
    assertThat(ids(search("NAME", mark + "!"))).containsExactly(bang);
    assertThat(ids(search("NAME", mark + "'"))).containsExactly(quote);
    assertThat(ids(search("NAME", "%%"))).isEmpty();
    assertThat(ids(search("NAME", mark.substring(1)))).isEmpty();
    assertThat(outcome(operator, searchRequest("NAME", "김", null, null)))
        .isEqualTo("400 COMMON_001_VALIDATION_FAILED");
  }

  @Test
  void 검색어가_없으면_최근_가입순이고_받는_사이_가입한_고객에_밀리지_않는다() throws Exception {
    List<String> expected = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      expected.add(0, saveCustomer(KycGrade.GENERAL).getCustomerId().toString());
    }

    JsonNode first = ok(operator, searchRequest(null, " ", null, 2));
    saveCustomer(KycGrade.GENERAL);
    JsonNode second = ok(operator, searchRequest(null, null, next(first), 3));

    List<String> received = new ArrayList<>(ids(first));
    received.addAll(ids(second));
    assertThat(received).isEqualTo(expected);

    assertThat(outcome(operator, searchRequest(null, null, null, 100))).isEqualTo("200");
    assertThat(outcome(operator, searchRequest(null, null, null, 101))).startsWith("400");
    assertThat(outcome(operator, searchRequest(null, null, null, 0))).startsWith("400");
    assertThat(outcome(operator, searchRequest(null, null, "!!", 10))).startsWith("400");
  }

  @Test
  void 고객과_계좌_상세를_주되_주민등록번호는_주지_않는다() throws Exception {
    Customer customer = saveCustomer(KycGrade.EDD);
    Account account = saveAccount(customer.getCustomerId(), "5000");
    jdbcTemplate.update(
        "update accounts set hold_amount = 1200 where account_id = ?", account.getAccountId());
    for (String grade : List.of("GENERAL", "EDD")) {
      jdbcTemplate.update(
          "insert into customer_risk_assessment_history (customer_id, kyc_grade, aml_risk_level, assessed_by, assessed_at)"
              + " values (?, ?, 'LOW', 'SYSTEM', now())",
          customer.getCustomerId(),
          grade);
    }

    JsonNode detail = ok(operator, get("/api/v1/admin/customers/" + customer.getCustomerId()));
    assertThat(detail.path("phone").asText()).isEqualTo("010-1234-5678");
    assertThat(detail.path("address").asText()).isEqualTo("서울특별시 강남구");
    assertThat(detail.at("/gradeHistory/0/kycGrade").asText()).isEqualTo("EDD");
    assertThat(detail.at("/gradeHistory/1/kycGrade").asText()).isEqualTo("GENERAL");
    assertThat(detail.at("/accounts/0/accountNumber").asText())
        .isEqualTo(account.getAccountNumber());

    JsonNode accountDetail = ok(operator, get("/api/v1/admin/accounts/" + account.getAccountId()));
    assertThat(new BigDecimal(accountDetail.path("balance").asText())).isEqualByComparingTo("5000");
    assertThat(new BigDecimal(accountDetail.path("availableBalance").asText()))
        .isEqualByComparingTo("3800");
    assertThat(accountDetail.path("customerName").asText()).isEqualTo(customer.getName());

    assertThat(detail.toString() + accountDetail)
        .doesNotContain(RESIDENT_REG_NO)
        .doesNotContain("1234567")
        .doesNotContainIgnoringCase("resident")
        .doesNotContain(customer.getResidentRegNoHash());
    for (String path : List.of("customers/0", "accounts/0", "accounts/0/transactions")) {
      assertThat(outcome(operator, get("/api/v1/admin/" + path)))
          .as(path)
          .isEqualTo("404 COMMON_004_NOT_FOUND");
    }
  }

  @Test
  void 거래내역은_양쪽_계좌에서_인증_대기와_취소까지_번호순으로_이어_받는다() throws Exception {
    Account from = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "10000");
    Account to = saveAccount(saveCustomer(KycGrade.GENERAL).getCustomerId(), "0");
    // 인증 대기 거래는 지급정지를 잡고 있어야 한다. 없으면 3분 뒤 만료 정리가 음수로 풀려다 오류 로그를 남기고,
    // 그 로그가 다른 시험의 출력에 섞인다.
    jdbcTemplate.update(
        "update accounts set hold_amount = 100 where account_id = ?", from.getAccountId());
    List<String> expected = new ArrayList<>();
    for (String status : List.of("COMPLETED", "PENDING_OTP", "CANCELLED", "COMPLETED")) {
      expected.add(0, saveTransfer(from.getAccountId(), to.getAccountId(), status));
    }
    // 같은 계좌로 보낸 것처럼 양쪽 조건에 모두 걸려도 한 번만 나와야 한다.
    String self = saveTransfer(from.getAccountId(), from.getAccountId(), "COMPLETED");

    JsonNode first = ok(operator, transactions(to, 2, null));
    saveTransfer(from.getAccountId(), to.getAccountId(), "COMPLETED");
    JsonNode second = ok(operator, transactions(to, 100, next(first)));
    List<String> received = new ArrayList<>(ids(first, "transactionId"));
    received.addAll(ids(second, "transactionId"));
    assertThat(received).isEqualTo(expected);
    assertThat(first.at("/content/0/direction").asText()).isEqualTo("IN");
    assertThat(first.at("/content/0/counterpartyAccountNumber").asText())
        .isEqualTo(from.getAccountNumber());

    JsonNode sent = ok(operator, transactions(from, 100, null));
    assertThat(ids(sent, "transactionId")).hasSize(6).contains(self).doesNotHaveDuplicates();
    assertThat(sent.at("/content/0/direction").asText()).isEqualTo("OUT");
    assertThat(sent.at("/content/0/balanceAfter").isNull()).isTrue();
  }

  @Test
  void 볼_때마다_화면과_건수만_남기고_검색어는_어디에도_남기지_않는다(CapturedOutput output) throws Exception {
    Customer customer = saveCustomer(KycGrade.GENERAL);
    Account account = saveAccount(customer.getCustomerId(), "1000");
    saveTransfer(account.getAccountId(), account.getAccountId(), "COMPLETED");

    search("LOGIN_ID", customer.getLoginId());
    ok(operator, get("/api/v1/admin/customers/" + customer.getCustomerId()));
    ok(operator, get("/api/v1/admin/accounts/" + account.getAccountId()));
    ok(operator, transactions(account, 20, null));
    ok(operator, get("/api/v1/admin/suspicious-transactions").param("size", "1"));
    // 없는 번호와 잘못된 요청은 본 자료가 없으므로 남기지 않는다.
    outcome(operator, get("/api/v1/admin/customers/0"));
    outcome(operator, searchRequest("NAME", "김", null, null));

    List<String> entries =
        jdbcTemplate.queryForList(
            "select target_type || ' ' || target_id || ' ' || (detail->>'screen') || ' ' || (request_id is not null)"
                + " from audit_log where event_type = 'PERSONAL_DATA_VIEWED' and actor_type = 'OPERATOR'"
                + " and actor_id = ? order by log_id",
            String.class,
            operator.id().toString());
    assertThat(entries)
        .containsExactly(
            "LIST CUSTOMER_SEARCH CUSTOMER_SEARCH true",
            "CUSTOMER " + customer.getCustomerId() + " CUSTOMER_DETAIL true",
            "ACCOUNT " + account.getAccountId() + " ACCOUNT_DETAIL true",
            "ACCOUNT " + account.getAccountId() + " ACCOUNT_TRANSACTIONS true",
            "LIST SUSPICIOUS_TRANSACTIONS SUSPICIOUS_TRANSACTIONS true");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from audit_log where detail::text like '%' || ? || '%'",
                Integer.class, customer.getLoginId()))
        .isZero();
    assertThat(output.getAll()).doesNotContain(customer.getLoginId());
  }

  private JsonNode search(String type, String keyword) throws Exception {
    return ok(operator, searchRequest(type, keyword, null, null));
  }

  private MockHttpServletRequestBuilder searchRequest(
      String type, String keyword, String cursor, Integer size) throws Exception {
    Map<String, Object> request = new HashMap<>();
    request.put("searchType", type);
    request.put("keyword", keyword);
    request.put("cursor", cursor);
    request.put("size", size);
    return body(post(SEARCH), request);
  }

  private static MockHttpServletRequestBuilder transactions(
      Account account, int size, String cursor) {
    MockHttpServletRequestBuilder request =
        get("/api/v1/admin/accounts/" + account.getAccountId() + "/transactions")
            .param("size", String.valueOf(size));
    return cursor == null ? request : request.param("cursor", cursor);
  }

  private String named(String name) {
    Long id = saveCustomer(KycGrade.GENERAL).getCustomerId();
    jdbcTemplate.update("update customers set name = ? where customer_id = ?", name, id);
    return id.toString();
  }

  private String saveTransfer(Long from, Long to, String status) {
    return jdbcTemplate.queryForObject(
        "insert into transactions (transaction_type, from_account_id, to_account_id, amount, idempotency_key, status)"
            + " values ('TRANSFER', ?, ?, 100, ?, ?) returning transaction_id::text",
        String.class,
        from,
        to,
        UUID.randomUUID().toString(),
        status);
  }

  private static List<String> ids(JsonNode page) {
    return ids(page, "customerId");
  }

  private static List<String> ids(JsonNode page, String field) {
    return StreamSupport.stream(page.path("content").spliterator(), false)
        .map(row -> row.path(field).asText())
        .toList();
  }

  private static String next(JsonNode page) {
    return page.path("nextCursor").asText();
  }
}
