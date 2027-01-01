package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountNumberGenerator;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.dto.AccountCloseResponse;
import com.jbank.account.dto.AccountDetailResponse;
import com.jbank.account.dto.AccountOpenRequest;
import com.jbank.account.dto.AccountOpenResponse;
import com.jbank.account.dto.AccountStatusChangeRequest;
import com.jbank.account.dto.AccountStatusChangeResponse;
import com.jbank.account.dto.CustomerAccountSummaryResponse;
import com.jbank.account.repository.AccountRepository;
import com.jbank.account.service.AccountService;
import com.jbank.account.service.PendingReleaseCloser;
import com.jbank.common.crypto.HmacKeyHolder;
import com.jbank.common.crypto.PiiEncryptionKeyHolder;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.global.config.ClockConfig;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.response.PageResponse;
import com.jbank.support.audit.AuditLogListener;
import com.jbank.support.audit.domain.AuditLog;
import com.jbank.support.audit.repository.AuditLogRepository;
import com.jbank.transfer.domain.PendingCredit;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.PendingCreditRepository;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
  PiiEncryptionKeyHolder.class,
  HmacKeyHolder.class,
  AccountNumberGenerator.class,
  AccountService.class,
  PendingReleaseCloser.class,
  ClockConfig.class,
  AuditLogListener.class
})
class AccountServiceIntegrationTest {

  @Container
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
  }

  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountRepository accountRepository;
  @Autowired private AccountService accountService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private AccountNumberGenerator accountNumberGenerator;
  @Autowired private AuditLogRepository auditLogRepository;
  @Autowired private TransactionRepository transactionRepository;
  @Autowired private PendingCreditRepository pendingCreditRepository;

  @Test
  void 정상_고객이면_잔액0원_계좌를_개설한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    AccountOpenRequest request = new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO);

    // when
    AccountOpenResponse response = accountService.open(request, customerId);

    // then
    assertThat(response.status()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(response.accountNumber()).startsWith("110-");
  }

  @Test
  void 초기입금이_0원이_아니면_거절한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    AccountOpenRequest request =
        new AccountOpenRequest(AccountType.CHECKING, new BigDecimal("1000"));

    // when & then
    assertThatThrownBy(() -> accountService.open(request, customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.COMMON_001_VALIDATION_FAILED));
  }

  @Test
  void EDD_대상_고객은_추가확인_전에는_계좌를_개설할_수_없다() {
    // given
    Long customerId = saveCustomer(KycGrade.EDD, RiskLevel.HIGH, CustomerStatus.ACTIVE);
    AccountOpenRequest request = new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO);

    // when & then
    assertThatThrownBy(() -> accountService.open(request, customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_005_CDD_NOT_COMPLETED));
  }

  @Test
  void 해지된_고객은_계좌를_개설할_수_없다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.CLOSED);
    AccountOpenRequest request = new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO);

    // when & then
    assertThatThrownBy(() -> accountService.open(request, customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_006_CUSTOMER_STATUS_INVALID));
  }

  @Test
  void 계좌_소유자가_조회하면_상세정보를_반환한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long accountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());

    // when
    AccountDetailResponse detail = accountService.getDetail(accountId, customerId);

    // then
    assertThat(detail.accountId()).isEqualTo(String.valueOf(accountId));
    assertThat(detail.customerId()).isEqualTo(String.valueOf(customerId));
    assertThat(detail.status()).isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  void 소유자가_아니면_조회를_거절한다() {
    // given
    Long ownerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long strangerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long accountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), ownerId)
                .accountId());

    // when & then
    assertThatThrownBy(() -> accountService.getDetail(accountId, strangerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.COMMON_003_FORBIDDEN));
  }

  @Test
  void 존재하지_않는_계좌를_조회하면_404에_해당하는_예외가_발생한다() {
    // when & then
    assertThatThrownBy(() -> accountService.getDetail(999_999L, 1L))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.COMMON_004_NOT_FOUND));
  }

  @Test
  void 잔액조회는_잔액에서_지급정지금액을_뺀_출금가능금액을_함께_반환한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account account =
        new Account(
            accountNumberGenerator.generate(),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            new BigDecimal("10000.00"),
            new BigDecimal("3000.00"),
            OffsetDateTime.now());
    Long accountId = accountRepository.saveAndFlush(account).getAccountId();

    // when
    var response = accountService.getBalance(accountId, customerId);

    // then
    assertThat(response.balance()).isEqualByComparingTo("10000.00");
    assertThat(response.holdAmount()).isEqualByComparingTo("3000.00");
    assertThat(response.availableBalance()).isEqualByComparingTo("7000.00");
  }

  @Test
  void 정지로_전이하면_상태가_바뀐다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long accountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());

    // when
    AccountStatusChangeResponse response =
        accountService.changeStatus(
            accountId, new AccountStatusChangeRequest(AccountStatus.SUSPENDED, "이상거래 의심"), 7L);

    // then
    assertThat(response.previousStatus()).isEqualTo(AccountStatus.ACTIVE);
    assertThat(response.status()).isEqualTo(AccountStatus.SUSPENDED);
    assertThat(accountService.getDetail(accountId, customerId).status())
        .isEqualTo(AccountStatus.SUSPENDED);
    assertThat(auditLogsFor(accountId))
        .anySatisfy(log -> assertThat(log.getEventType()).isEqualTo("ACCOUNT_STATUS_CHANGED"));
  }

  @Test
  void 허용되지_않는_전이는_거절한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long accountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());

    // when & then
    assertThatThrownBy(
            () ->
                accountService.changeStatus(
                    accountId,
                    new AccountStatusChangeRequest(AccountStatus.CLOSED, "임의 해지 시도"),
                    7L))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_007_INVALID_STATUS_TRANSITION));
  }

  @Test
  void 잔액과_지급정지금액이_0원이면_해지된다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long accountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());

    // when
    AccountCloseResponse response = accountService.close(accountId, customerId);

    // then
    assertThat(response.status()).isEqualTo(AccountStatus.CLOSED);
    assertThat(response.closedAt()).isNotNull();
    assertThat(auditLogsFor(accountId))
        .anySatisfy(log -> assertThat(log.getEventType()).isEqualTo("ACCOUNT_STATUS_CHANGED"));
  }

  @Test
  void 잔액이_0원이_아니면_해지를_거절한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account account =
        new Account(
            accountNumberGenerator.generate(),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            new BigDecimal("1000.00"),
            BigDecimal.ZERO,
            OffsetDateTime.now());
    Long accountId = accountRepository.saveAndFlush(account).getAccountId();

    // when & then
    assertThatThrownBy(() -> accountService.close(accountId, customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_008_BALANCE_NOT_ZERO));
  }

  @Test
  void 반영을_기다리는_입금이_있으면_보이는_잔액이_0원이어도_해지를_거절한다() {
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account to = saveZeroAccount(customerId);
    Account from = saveZeroAccount(customerId);
    Transaction transfer =
        transactionRepository.saveAndFlush(
            new Transaction(
                TransactionType.TRANSFER,
                from.getAccountId(),
                to.getAccountId(),
                new BigDecimal("100.00"),
                UUID.randomUUID().toString(),
                null));
    pendingCreditRepository.saveAndFlush(
        new PendingCredit(
            transfer.getTransactionId(), to.getAccountId(), new BigDecimal("100.00")));

    assertThatThrownBy(() -> accountService.close(to.getAccountId(), customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_012_PENDING_CREDIT_EXISTS));
  }

  @Test
  void 이_계좌로_들어올_인증_대기_이체가_있으면_해지를_거절한다() {
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account to = saveZeroAccount(customerId);
    Account from = saveZeroAccount(customerId);
    Transaction transfer =
        new Transaction(
            TransactionType.TRANSFER,
            from.getAccountId(),
            to.getAccountId(),
            new BigDecimal("20000000.00"),
            UUID.randomUUID().toString(),
            null);
    transfer.markPendingOtp();
    transactionRepository.saveAndFlush(transfer);

    assertThatThrownBy(() -> accountService.close(to.getAccountId(), customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_012_PENDING_CREDIT_EXISTS));
  }

  @Test
  void 가입_중인_상품이_있으면_잔액이_0원이어도_해지를_거절한다() {
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account account = saveZeroAccount(customerId);
    saveContract(account, "MATURED");
    saveContract(account, "ACTIVE");

    assertThatThrownBy(() -> accountService.close(account.getAccountId(), customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_013_ACTIVE_CONTRACT_EXISTS));
    assertThat(accountRepository.findById(account.getAccountId()).orElseThrow().getStatus())
        .isEqualTo(AccountStatus.ACTIVE);
  }

  @Test
  void 만기되거나_해지된_상품만_있으면_계좌를_해지할_수_있다() {
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Account account = saveZeroAccount(customerId);
    saveContract(account, "MATURED");
    saveContract(account, "TERMINATED");
    // 다른 계좌의 가입 중인 상품은 영향을 주지 않는다.
    saveContract(saveZeroAccount(customerId), "ACTIVE");

    assertThat(accountService.close(account.getAccountId(), customerId).status())
        .isEqualTo(AccountStatus.CLOSED);
  }

  private void saveContract(Account account, String status) {
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)"
            + " values ('CLOSE-TEST', '해지 검증용', 0.0300, 1000, 12) on conflict do nothing");
    jdbcTemplate.update(
        "insert into product_contracts (customer_id, product_code, account_id, subscription_amount, subscribed_at, maturity_at, status)"
            + " values (?, 'CLOSE-TEST', ?, 1000, now(), now(), ?)",
        account.getCustomerId(),
        account.getAccountId(),
        status);
  }

  private Account saveZeroAccount(Long customerId) {
    return accountRepository.saveAndFlush(
        new Account(
            accountNumberGenerator.generate(),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            OffsetDateTime.now()));
  }

  @Test
  void 고객의_계좌목록을_페이지로_조회한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    accountService.open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId);
    accountService.open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId);

    // when
    PageResponse<CustomerAccountSummaryResponse> response =
        accountService.listByCustomer(customerId, null, PageRequest.of(0, 20));

    // then
    assertThat(response.totalElements()).isEqualTo(2);
    assertThat(response.content())
        .allSatisfy(item -> assertThat(item.customerId()).isEqualTo(String.valueOf(customerId)));
  }

  @Test
  void 상태필터를_주면_해당_상태의_계좌만_반환한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    Long activeAccountId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());
    Long toSuspendId =
        Long.valueOf(
            accountService
                .open(new AccountOpenRequest(AccountType.CHECKING, BigDecimal.ZERO), customerId)
                .accountId());
    accountService.changeStatus(
        toSuspendId, new AccountStatusChangeRequest(AccountStatus.SUSPENDED, "테스트"), 7L);

    // when
    PageResponse<CustomerAccountSummaryResponse> response =
        accountService.listByCustomer(
            customerId, List.of(AccountStatus.SUSPENDED), PageRequest.of(0, 20));

    // then
    assertThat(response.totalElements()).isEqualTo(1);
    assertThat(response.content().get(0).accountId()).isEqualTo(String.valueOf(toSuspendId));
    assertThat(response.content().get(0).accountId()).isNotEqualTo(String.valueOf(activeAccountId));
  }

  @Test
  void 계좌_행이_갱신돼도_목록_순서는_계좌ID_오름차순이다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    List<String> openedOrder = saveAccounts(customerId, 3);
    forceSequentialScan();
    assertThat(listedIds(customerId, null, PageRequest.of(0, 20))).isEqualTo(openedOrder);

    // when
    moveRowToEnd(openedOrder.get(0));

    // then
    assertThat(physicalOrder(customerId)).isNotEqualTo(openedOrder);
    assertThat(listedIds(customerId, null, PageRequest.of(0, 20))).isEqualTo(openedOrder);
    assertThat(listedIds(customerId, List.of(AccountStatus.ACTIVE), PageRequest.of(0, 20)))
        .isEqualTo(openedOrder);
  }

  @Test
  void 페이지를_넘기는_사이_계좌가_갱신돼도_중복과_누락이_없다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    List<String> openedOrder = saveAccounts(customerId, 3);
    forceSequentialScan();

    // when
    List<String> collected = new ArrayList<>(listedIds(customerId, null, PageRequest.of(0, 2)));
    moveRowToEnd(collected.get(0));
    collected.addAll(listedIds(customerId, null, PageRequest.of(1, 2)));

    // then
    assertThat(collected).containsExactlyElementsOf(openedOrder);
  }

  @Test
  void 요청한_정렬의_값이_같으면_계좌ID_오름차순으로_정한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    List<String> openedOrder = saveAccounts(customerId, 4);
    accountService.changeStatus(
        Long.valueOf(openedOrder.get(1)),
        new AccountStatusChangeRequest(AccountStatus.SUSPENDED, "테스트"),
        7L);
    accountRepository.flush();
    forceSequentialScan();
    moveRowToEnd(openedOrder.get(0));

    // when
    List<String> byStatus =
        listedIds(customerId, null, PageRequest.of(0, 20, Sort.by("status").descending()));
    List<String> byIdDescending =
        listedIds(customerId, null, PageRequest.of(0, 20, Sort.by("accountId").descending()));

    // then
    assertThat(byStatus)
        .containsExactly(
            openedOrder.get(1), openedOrder.get(0), openedOrder.get(2), openedOrder.get(3));
    assertThat(byIdDescending)
        .containsExactly(
            openedOrder.get(3), openedOrder.get(2), openedOrder.get(1), openedOrder.get(0));
  }

  @Test
  void 상태를_여러_개_주면_그중_하나인_계좌만_반환하고_빈_목록이면_전체를_반환한다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    List<String> ids = saveAccounts(customerId, 4);
    accountService.close(Long.valueOf(ids.get(0)), customerId);
    accountService.changeStatus(
        Long.valueOf(ids.get(1)),
        new AccountStatusChangeRequest(AccountStatus.SUSPENDED, "테스트"),
        7L);
    accountService.changeStatus(
        Long.valueOf(ids.get(2)), new AccountStatusChangeRequest(AccountStatus.DORMANT, "테스트"), 7L);

    // when & then
    assertThat(
            listedIds(
                customerId,
                List.of(AccountStatus.ACTIVE, AccountStatus.SUSPENDED, AccountStatus.DORMANT),
                PageRequest.of(0, 20)))
        .containsExactly(ids.get(1), ids.get(2), ids.get(3));
    assertThat(listedIds(customerId, List.of(), PageRequest.of(0, 20)))
        .containsExactlyElementsOf(ids);
  }

  @Test
  void 해지_계좌가_한_페이지를_넘어도_정상_계좌가_첫_페이지에_나온다() {
    // given
    Long customerId = saveCustomer(KycGrade.GENERAL, RiskLevel.LOW, CustomerStatus.ACTIVE);
    saveAccounts(customerId, 21).forEach(id -> accountService.close(Long.valueOf(id), customerId));
    String activeId = saveAccounts(customerId, 1).get(0);

    // when & then
    assertThat(listedIds(customerId, List.of(AccountStatus.ACTIVE), PageRequest.of(0, 20)))
        .containsExactly(activeId);
  }

  private List<String> saveAccounts(Long customerId, int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> String.valueOf(saveZeroAccount(customerId).getAccountId()))
        .toList();
  }

  private List<String> listedIds(
      Long customerId, List<AccountStatus> statuses, PageRequest pageRequest) {
    return accountService.listByCustomer(customerId, statuses, pageRequest).content().stream()
        .map(CustomerAccountSummaryResponse::accountId)
        .toList();
  }

  // ORDER BY가 없으면 행의 물리 순서가 그대로 드러나는 실행계획으로 고정한다. 통계가 없는 작은 테이블은
  // 비트맵 스캔을 골라 결함이 있어도 순서가 유지돼 보인다. 설정은 테스트 트랜잭션과 함께 사라진다.
  private void forceSequentialScan() {
    jdbcTemplate.execute("set local enable_indexscan = off");
    jdbcTemplate.execute("set local enable_bitmapscan = off");
    jdbcTemplate.execute("set local enable_indexonlyscan = off");
  }

  // PostgreSQL의 UPDATE는 새 행 버전을 뒤에 쓴다. 거래로 잔액이 바뀔 때와 같은 이동이다.
  private void moveRowToEnd(String accountId) {
    jdbcTemplate.update(
        "update accounts set updated_at = now() where account_id = ?", Long.valueOf(accountId));
  }

  private List<String> physicalOrder(Long customerId) {
    return jdbcTemplate.queryForList(
        "select account_id::text from accounts where customer_id = ? order by ctid",
        String.class,
        customerId);
  }

  private Long saveCustomer(KycGrade kycGrade, RiskLevel riskLevel, CustomerStatus status) {
    Customer customer =
        new Customer(
            "정민성",
            "user-" + System.nanoTime(),
            "hash-" + System.nanoTime(),
            "900101-1234567",
            "hash-" + System.nanoTime(),
            LocalDate.of(1990, 1, 1),
            "010-1234-5678",
            "서울특별시 강남구",
            "회사원",
            IdentityVerificationMethod.FACE_TO_FACE,
            OffsetDateTime.now(),
            kycGrade,
            riskLevel,
            null,
            null,
            status);
    return customerRepository.saveAndFlush(customer).getCustomerId();
  }

  private List<AuditLog> auditLogsFor(Long accountId) {
    return auditLogRepository.findAll().stream()
        .filter(log -> log.getTargetId().equals(String.valueOf(accountId)))
        .toList();
  }
}
