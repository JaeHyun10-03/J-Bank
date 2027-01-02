package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import com.jbank.product.service.ProductService;
import com.jbank.support.ctr.domain.CtrReportStatus;
import com.jbank.support.ctr.repository.CtrReportQueueRepository;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.TransactionRepository;
import com.jbank.transfer.service.DepositService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.test.JobLauncherTestUtils;
import org.springframework.batch.test.context.SpringBatchTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 고액현금거래 판별 배치 잡(구현계획 W5)이 기준 금액 초과 여부를 정확히 판별하고 재실행에 안전한지 검증한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
// 입금 반영 워커는 끄고, 반영이 필요하면 테스트가 반영 서비스를 직접 부른다(ADR 0012).
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
@SpringBatchTest
class CtrDetectionJobIntegrationTest {

  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  static {
    POSTGRES.start();
    REDIS.start();
  }

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.data.redis.host", REDIS::getHost);
    registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.jwt.secret", () -> "test-secret-key-at-least-32-bytes-long-for-hs256");
    registry.add("jbank.batch.ctr.threshold-amount", () -> "1000");
  }

  @Autowired private JobLauncherTestUtils jobLauncherTestUtils;

  @Autowired
  @Qualifier("ctrDetectionJob")
  private Job ctrDetectionJob;

  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountRepository accountRepository;
  @Autowired private TransactionRepository transactionRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ProductRepository productRepository;
  @Autowired private ProductContractRepository productContractRepository;
  @Autowired private ProductService productService;
  @Autowired private DepositService depositService;
  @Autowired private CtrReportQueueRepository ctrReportQueueRepository;

  @BeforeEach
  void setJob() {
    jobLauncherTestUtils.setJob(ctrDetectionJob);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount,"
            + " contract_period_months) values ('j-kids', '적금', 0.035, 1000, 60)"
            + " on conflict do nothing");
  }

  @Test
  void 하루_현금거래_합계가_기준_미만이면_적재하지_않는다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    saveCompletedCashTransaction(
        TransactionType.DEPOSIT, null, account, new BigDecimal("500"), "2026-08-12T10:00:00+09:00");

    JobExecution execution =
        jobLauncherTestUtils.launchJob(
            new JobParametersBuilder().addString("runDate", "2026-08-12").toJobParameters());

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            ctrReportQueueRepository.existsByCustomerIdAndAccountIdAndTransactionDate(
                customerId, account.getAccountId(), LocalDate.of(2026, 8, 12)))
        .isFalse();
  }

  @Test
  void 같은_고객의_여러_계좌_합계가_기준을_넘으면_계좌별로_적재한다() throws Exception {
    Long customerId = saveCustomer();
    Account accountA = saveAccount(customerId);
    Account accountB = saveAccount(customerId);
    saveCompletedCashTransaction(
        TransactionType.DEPOSIT,
        null,
        accountA,
        new BigDecimal("600"),
        "2026-08-13T09:00:00+09:00");
    saveCompletedCashTransaction(
        TransactionType.WITHDRAWAL,
        accountB,
        null,
        new BigDecimal("500"),
        "2026-08-13T15:00:00+09:00");

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-13").toJobParameters());

    LocalDate transactionDate = LocalDate.of(2026, 8, 13);
    assertThat(
            ctrReportQueueRepository.existsByCustomerIdAndAccountIdAndTransactionDate(
                customerId, accountA.getAccountId(), transactionDate))
        .isTrue();
    assertThat(
            ctrReportQueueRepository.existsByCustomerIdAndAccountIdAndTransactionDate(
                customerId, accountB.getAccountId(), transactionDate))
        .isTrue();
    assertThat(ctrReportQueueRepository.findAll())
        .allMatch(report -> report.getStatus() == CtrReportStatus.LOGGED);
  }

  @Test
  void 같은_기준일_파라미터로_두번_실행하면_두번째_실행을_막는다() throws Exception {
    Long customerId = saveCustomer();
    saveAccount(customerId);

    JobParameters parameters =
        new JobParametersBuilder().addString("runDate", "2026-08-16").toJobParameters();
    jobLauncherTestUtils.launchJob(parameters);

    assertThatThrownBy(
            () ->
                jobLauncherTestUtils
                    .getJobLauncher()
                    .run(jobLauncherTestUtils.getJob(), parameters))
        .isInstanceOf(JobInstanceAlreadyCompleteException.class);
  }

  @Test
  void 같은_기준일로_재실행해도_중복_적재하지_않는다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    saveCompletedCashTransaction(
        TransactionType.DEPOSIT,
        null,
        account,
        new BigDecimal("1500"),
        "2026-08-14T10:00:00+09:00");

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-14").toJobParameters());
    jobLauncherTestUtils
        .getJobLauncher()
        .run(
            jobLauncherTestUtils.getJob(),
            jobLauncherTestUtils
                .getUniqueJobParametersBuilder()
                .addString("runDate", "2026-08-14")
                .toJobParameters());

    long count =
        ctrReportQueueRepository.findAll().stream()
            .filter(
                report ->
                    report.getCustomerId().equals(customerId)
                        && report.getAccountId().equals(account.getAccountId())
                        && report.getTransactionDate().equals(LocalDate.of(2026, 8, 14)))
            .count();
    assertThat(count).isEqualTo(1);
  }

  // 운영 컨테이너의 시간대는 UTC다. 어느 시간대에서 돌아도 기준일은 한국 시각의 하루여야 한다.
  @ParameterizedTest
  @CsvSource({"UTC, 2026-09-10", "Asia/Seoul, 2026-09-20"})
  void 기준일은_서버_시간대와_관계없이_한국_시각의_하루다(String zone, LocalDate day) throws Exception {
    Account account = saveAccount(saveCustomer());
    LocalDate next = day.plusDays(1);
    // 넣을 거래: 첫 순간과 마지막 순간. 뺄 거래: 전날의 마지막, 다음 날의 첫 순간과 08:59.
    deposit(account, "700", day + "T00:00:00+09:00");
    deposit(account, "800", day + "T23:59:59.999999+09:00");
    deposit(account, "10000", day.minusDays(1) + "T23:59:59.999999+09:00");
    deposit(account, "20000", next + "T00:00:00+09:00");
    deposit(account, "40000", next + "T08:59:00+09:00");

    TimeZone original = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone(zone));
    try {
      jobLauncherTestUtils.launchJob(
          new JobParametersBuilder().addString("runDate", day.toString()).toJobParameters());
    } finally {
      TimeZone.setDefault(original);
    }

    assertThat(ctrReportQueueRepository.findAll())
        .filteredOn(report -> report.getAccountId().equals(account.getAccountId()))
        .singleElement()
        .satisfies(
            report -> {
              assertThat(report.getTransactionDate()).isEqualTo(day);
              assertThat(report.getTotalCashAmount()).isEqualByComparingTo("1500");
            });
  }

  @Test
  void 상품_가입은_현금거래가_아니라_합계에_넣지_않는다() throws Exception {
    Account account = saveAccount(saveCustomer());
    LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
    depositService.deposit(
        account.getAccountId(),
        new BigDecimal("200000"),
        UUID.randomUUID().toString(),
        account.getCustomerId());
    productService.subscribe(
        "j-kids",
        new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("100000")),
        UUID.randomUUID().toString(),
        account.getCustomerId());

    launch(today);

    assertThat(totalCash(account)).isEqualByComparingTo("200000");
  }

  @Test
  void 이전_버전이_출금으로_적은_가입도_합계에서_뺀다() throws Exception {
    Account account = saveAccount(saveCustomer());
    Long contractId = saveContract(account, "100000");
    withdraw(account, "100000", "SUBSCRIBE-" + contractId, "2026-10-11T10:00:00+09:00");
    withdraw(account, "1500", "CASH-" + contractId, "2026-10-11T11:00:00+09:00");

    launch(LocalDate.of(2026, 10, 11));

    assertThat(totalCash(account)).isEqualByComparingTo("1500");
  }

  @Test
  void 계약을_지급한_거래는_현금이_아니므로_합계에_넣지_않는다() throws Exception {
    Account account = saveAccount(saveCustomer());
    for (TransactionType type :
        List.of(
            TransactionType.MATURITY_PRINCIPAL,
            TransactionType.TERMINATED_PRINCIPAL,
            TransactionType.UNPAID_PRINCIPAL,
            TransactionType.INTEREST)) {
      saveCompletedCashTransaction(
          type, null, account, new BigDecimal("20000000"), "2026-10-13T10:00:00+09:00");
    }
    deposit(account, "1700", "2026-10-13T11:00:00+09:00");

    launch(LocalDate.of(2026, 10, 13));

    assertThat(totalCash(account)).isEqualByComparingTo("1700");
  }

  // 키 형식을 제한하기 전에는 고객이 가입의 키를 먼저 써서 출금할 수 있었다. 그 거래는 현금 출금이다.
  @Test
  void 키만_같고_금액이나_계좌가_계약과_다른_출금은_현금으로_센다() throws Exception {
    Account account = saveAccount(saveCustomer());
    Account other = saveAccount(saveCustomer());
    Long contractId = saveContract(account, "100000");
    Long othersContractId = saveContract(other, "3000");
    withdraw(account, "2000", "SUBSCRIBE-" + contractId, "2026-10-12T10:00:00+09:00");
    withdraw(account, "3000", "SUBSCRIBE-" + othersContractId, "2026-10-12T11:00:00+09:00");

    launch(LocalDate.of(2026, 10, 12));

    assertThat(totalCash(account)).isEqualByComparingTo("5000");
  }

  private void launch(LocalDate day) throws Exception {
    assertThat(
            jobLauncherTestUtils
                .launchJob(
                    new JobParametersBuilder()
                        .addString("runDate", day.toString())
                        .toJobParameters())
                .getStatus())
        .isEqualTo(BatchStatus.COMPLETED);
  }

  private BigDecimal totalCash(Account account) {
    return ctrReportQueueRepository.findAll().stream()
        .filter(report -> report.getAccountId().equals(account.getAccountId()))
        .map(report -> report.getTotalCashAmount())
        .reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private Long saveContract(Account account, String amount) {
    OffsetDateTime subscribedAt = OffsetDateTime.parse("2026-10-11T10:00:00+09:00");
    return productContractRepository
        .save(
            new ProductContract(
                account.getCustomerId(),
                productRepository.findById("j-kids").orElseThrow(),
                account.getAccountId(),
                new BigDecimal(amount),
                subscribedAt,
                subscribedAt.plusMonths(60),
                null))
        .getContractId();
  }

  private void withdraw(Account account, String amount, String key, String processedAt) {
    Transaction transaction =
        new Transaction(
            TransactionType.WITHDRAWAL,
            account.getAccountId(),
            null,
            new BigDecimal(amount),
            key,
            null);
    transaction.complete(OffsetDateTime.parse(processedAt));
    transactionRepository.save(transaction);
  }

  private void deposit(Account account, String amount, String processedAt) {
    saveCompletedCashTransaction(
        TransactionType.DEPOSIT, null, account, new BigDecimal(amount), processedAt);
  }

  private void saveCompletedCashTransaction(
      TransactionType type, Account from, Account to, BigDecimal amount, String processedAt) {
    Transaction transaction =
        new Transaction(
            type,
            from == null ? null : from.getAccountId(),
            to == null ? null : to.getAccountId(),
            amount,
            "CTR-" + System.nanoTime(),
            "CTR 테스트");
    transaction = transactionRepository.save(transaction);
    transaction.complete(OffsetDateTime.parse(processedAt));
    transactionRepository.save(transaction);
  }

  private Long saveCustomer() {
    Customer customer =
        new Customer(
            "정민성",
            "ctr-user-" + System.nanoTime(),
            "hash-" + System.nanoTime(),
            "900101-1234567",
            "hash-" + System.nanoTime(),
            LocalDate.of(1990, 1, 1),
            "010-1234-5678",
            "서울특별시 강남구",
            "회사원",
            IdentityVerificationMethod.FACE_TO_FACE,
            OffsetDateTime.now(),
            KycGrade.GENERAL,
            RiskLevel.LOW,
            null,
            null,
            CustomerStatus.ACTIVE);
    return customerRepository.saveAndFlush(customer).getCustomerId();
  }

  private Account saveAccount(Long customerId) {
    Account account =
        new Account(
            "110-" + System.nanoTime(),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            OffsetDateTime.now());
    return accountRepository.saveAndFlush(account);
  }
}
