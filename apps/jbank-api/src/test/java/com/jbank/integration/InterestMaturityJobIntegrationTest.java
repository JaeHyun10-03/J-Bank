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
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.Product;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.domain.ProductStatus;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.TimeZone;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 이자 계산·만기 처리 배치 잡(구현계획 W5)이 실제로 이자를 지급하고 재실행을 막는지 검증한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
// 입금 반영 워커는 끄고, 반영이 필요하면 테스트가 반영 서비스를 직접 부른다(ADR 0012).
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
@SpringBatchTest
@ExtendWith(OutputCaptureExtension.class)
class InterestMaturityJobIntegrationTest {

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
  }

  @Autowired private JobLauncherTestUtils jobLauncherTestUtils;

  @Autowired
  @Qualifier("interestMaturityJob")
  private Job interestMaturityJob;

  @Autowired private ProductRepository productRepository;
  @MockitoSpyBean private ProductContractRepository productContractRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountRepository accountRepository;
  @MockitoSpyBean private TransactionRepository transactionRepository;

  // 잡이 여러 개 등록된 애플리케이션 컨텍스트에서는 JobLauncherTestUtils가 잡을 자동으로
  // 못 찾으므로 명시적으로 지정한다.
  @BeforeEach
  void setJob() {
    jobLauncherTestUtils.setJob(interestMaturityJob);
  }

  @Test
  void 만기_도래한_계약에_원금과_이자를_지급하고_계약을_만기로_전환한다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    Product product = saveProduct("SAV-BATCH-001", new BigDecimal("0.0320"), 12);
    ProductContract contract =
        saveContract(
            customerId,
            product.getProductCode(),
            account.getAccountId(),
            new BigDecimal("1000000.00"),
            OffsetDateTime.parse("2026-08-11T00:00:00+09:00"));

    JobExecution execution =
        jobLauncherTestUtils.launchJob(
            new JobParametersBuilder().addString("runDate", "2026-08-11").toJobParameters());

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);

    Account updatedAccount = accountRepository.findById(account.getAccountId()).orElseThrow();
    assertThat(updatedAccount.getCurrentBalanceCache()).isEqualByComparingTo("1027080");

    ProductContract updatedContract =
        productContractRepository.findById(contract.getContractId()).orElseThrow();
    assertThat(updatedContract.getStatus()).isEqualTo(ContractStatus.MATURED);

    assertThat(transactionRepository.findByIdempotencyKey("INTEREST-" + contract.getContractId()))
        .hasValueSatisfying(
            transaction -> {
              assertThat(transaction.getTransactionType()).isEqualTo(TransactionType.INTEREST);
              assertThat(transaction.getStatus()).isEqualTo(TransactionStatus.COMPLETED);
              assertThat(transaction.getAmount()).isEqualByComparingTo("27080");
            });
  }

  @Test
  void 만기가_아직_안된_계약은_건드리지_않는다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    Product product = saveProduct("SAV-BATCH-002", new BigDecimal("0.0320"), 12);
    ProductContract contract =
        saveContract(
            customerId,
            product.getProductCode(),
            account.getAccountId(),
            new BigDecimal("1000000.00"),
            OffsetDateTime.parse("2026-09-01T00:00:00+09:00"));

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-01-01").toJobParameters());

    Account untouchedAccount = accountRepository.findById(account.getAccountId()).orElseThrow();
    assertThat(untouchedAccount.getCurrentBalanceCache()).isEqualByComparingTo("0.00");

    ProductContract untouchedContract =
        productContractRepository.findById(contract.getContractId()).orElseThrow();
    assertThat(untouchedContract.getStatus()).isEqualTo(ContractStatus.ACTIVE);
  }

  @Test
  void 같은_기준일로_두번_실행하면_두번째_실행을_막는다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    Product product = saveProduct("SAV-BATCH-003", new BigDecimal("0.0320"), 12);
    saveContract(
        customerId,
        product.getProductCode(),
        account.getAccountId(),
        new BigDecimal("1000000.00"),
        OffsetDateTime.parse("2026-08-11T00:00:00+09:00"));

    JobParameters parameters =
        new JobParametersBuilder().addString("runDate", "2026-03-01").toJobParameters();
    jobLauncherTestUtils.launchJob(parameters);

    assertThatThrownBy(
            () ->
                jobLauncherTestUtils
                    .getJobLauncher()
                    .run(jobLauncherTestUtils.getJob(), parameters))
        .isInstanceOf(JobInstanceAlreadyCompleteException.class);
  }

  @Test
  void 여러_청크의_계약을_누락없이_처리하고_다른_날_재실행해도_중복입금하지_않는다() throws Exception {
    // given
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    Product product = saveProduct("SAV-MULTI-CHUNK", new BigDecimal("0.0320"), 12);
    for (int i = 0; i < 205; i++) {
      saveContract(
          customerId,
          product.getProductCode(),
          account.getAccountId(),
          new BigDecimal("1000000"),
          OffsetDateTime.parse("2025-01-01T00:00:00+09:00"));
    }
    // when
    JobExecution first =
        jobLauncherTestUtils.launchJob(
            new JobParametersBuilder().addString("runDate", "2025-01-02").toJobParameters());
    JobExecution second =
        jobLauncherTestUtils.launchJob(
            new JobParametersBuilder().addString("runDate", "2025-01-03").toJobParameters());
    // then
    assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo(new BigDecimal("1027080").multiply(new BigDecimal("205")));
    assertThat(
            productContractRepository
                .findByCustomerId(customerId, PageRequest.of(0, 300))
                .getContent())
        .hasSize(205)
        .allMatch(c -> c.getStatus() == ContractStatus.MATURED);
    assertThat(ledgerOf(account)).hasSize(410).doesNotHaveDuplicates();
    assertBalance(account, "210551400");
  }

  @Test
  void 만기_전환_저장_실패시_이자도_롤백하고_재시작하면_한번만_지급한다() throws Exception {
    // given
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId);
    Product product = saveProduct("SAV-ATOMIC-FAILURE", new BigDecimal("0.0320"), 12);
    ProductContract contract =
        saveContract(
            customerId,
            product.getProductCode(),
            account.getAccountId(),
            new BigDecimal("1000000"),
            OffsetDateTime.parse("2024-01-01T00:00:00+09:00"));
    JobParameters parameters =
        new JobParametersBuilder().addString("runDate", "2024-01-02").toJobParameters();
    Mockito.doThrow(new IllegalStateException("계약 저장 장애"))
        .when(productContractRepository)
        .finishIfActive(ArgumentMatchers.any(), ArgumentMatchers.any());
    // when
    JobExecution failed;
    try {
      failed = jobLauncherTestUtils.launchJob(parameters);
    } finally {
      Mockito.reset(productContractRepository);
    }
    // then
    assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo("0");
    assertThat(
            productContractRepository.findById(contract.getContractId()).orElseThrow().getStatus())
        .isEqualTo(ContractStatus.ACTIVE);
    assertThat(transactionRepository.findByIdempotencyKey("INTEREST-" + contract.getContractId()))
        .isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from ledger_entries where account_id = ?",
                Long.class,
                account.getAccountId()))
        .isZero();
    assertThat(jobLauncherTestUtils.launchJob(parameters).getStatus())
        .isEqualTo(BatchStatus.COMPLETED);
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo("1027080");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from ledger_entries where account_id = ?",
                Long.class,
                account.getAccountId()))
        .isEqualTo(2L);
  }

  @Test
  void 원금과_이자가_거래와_원장에_각_한_건씩_남고_잔액이_원장_합과_같다() throws Exception {
    Account account = saveAccount(saveCustomer());
    ProductContract contract =
        saveMaturedContract("SAV-LEDGER", "0.0320", account, "1000000", "2023-01-01");

    assertThat(launch("2023-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertThat(ledgerOf(account))
        .containsExactly(
            "MATURITY_PRINCIPAL:PRINCIPAL-" + contract.getContractId() + ":CREDIT:1000000.00",
            "INTEREST:INTEREST-" + contract.getContractId() + ":CREDIT:27080.00");
    assertBalance(account, "1027080");
  }

  @Test
  void 이자가_0원이면_원금만_지급하고_만기로_전환한다() throws Exception {
    // 10원 × 3.2% = 0.32원 → 절사하면 0원
    Account account = saveAccount(saveCustomer());
    ProductContract contract =
        saveMaturedContract("SAV-ZERO", "0.0320", account, "10", "2022-01-01");

    assertThat(launch("2022-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertThat(ledgerOf(account))
        .containsExactly(
            "MATURITY_PRINCIPAL:PRINCIPAL-" + contract.getContractId() + ":CREDIT:10.00");
    assertBalance(account, "10");
    assertThat(statusOf(contract)).isEqualTo(ContractStatus.MATURED);
  }

  @Test
  void 원금_저장_뒤_이자_저장이_실패하면_원금도_되돌리고_재시작하면_한번만_지급한다() throws Exception {
    Account account = saveAccount(saveCustomer());
    ProductContract contract =
        saveMaturedContract("SAV-MID-FAIL", "0.0320", account, "1000000", "2021-01-01");
    Mockito.doThrow(new IllegalStateException("이자 거래 저장 장애"))
        .when(transactionRepository)
        .save(
            ArgumentMatchers.argThat(
                transaction ->
                    transaction != null
                        && transaction.getTransactionType() == TransactionType.INTEREST));

    BatchStatus failed;
    try {
      failed = launch("2021-01-02");
    } finally {
      Mockito.reset(transactionRepository);
    }

    assertThat(failed).isEqualTo(BatchStatus.FAILED);
    assertThat(ledgerOf(account)).isEmpty();
    assertBalance(account, "0");
    assertThat(statusOf(contract)).isEqualTo(ContractStatus.ACTIVE);

    assertThat(launch("2021-01-02")).isEqualTo(BatchStatus.COMPLETED);
    assertThat(launch("2021-01-03")).isEqualTo(BatchStatus.COMPLETED);
    assertThat(ledgerOf(account)).hasSize(2);
    assertBalance(account, "1027080");
  }

  @Test
  void 해지된_계좌의_계약은_보류하고_경고하며_같은_청크의_다른_계약은_지급한다(CapturedOutput output) throws Exception {
    Account closed = saveAccount(saveCustomer());
    closed.close();
    accountRepository.saveAndFlush(closed);
    Account normal = saveAccount(saveCustomer());
    ProductContract held =
        saveMaturedContract("SAV-CLOSED", "0.0320", closed, "1000000", "2020-01-01");
    ProductContract paid =
        saveMaturedContract("SAV-NORMAL", "0.0320", normal, "1000000", "2020-01-01");

    assertThat(launch("2020-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertThat(ledgerOf(closed)).isEmpty();
    assertBalance(closed, "0");
    assertThat(statusOf(held)).isEqualTo(ContractStatus.ACTIVE);
    assertBalance(normal, "1027080");
    assertThat(statusOf(paid)).isEqualTo(ContractStatus.MATURED);
    String warning = "만기 지급 보류: 가입 계좌가 해지되어 운영자 확인이 필요합니다. contractId=" + held.getContractId();
    assertThat(output.getOut()).containsOnlyOnce(warning);

    // 다음 실행에서도 잊지 않고 다시 알린다.
    launch("2020-01-03");
    assertThat(output.getOut().split(java.util.regex.Pattern.quote(warning), -1)).hasSize(3);
    assertBalance(normal, "1027080");
  }

  @ParameterizedTest
  @CsvSource({"SUSPENDED,2019-01-01,2019-01-02", "DORMANT,2018-01-01,2018-01-02"})
  void 정지_휴면_계좌에는_지급한다(AccountStatus status, String maturityDate, String runDate) throws Exception {
    Account account = saveAccount(saveCustomer());
    account.changeStatus(status);
    accountRepository.saveAndFlush(account);
    ProductContract contract =
        saveMaturedContract("SAV-" + status, "0.0320", account, "1000000", maturityDate);

    assertThat(launch(runDate)).isEqualTo(BatchStatus.COMPLETED);

    assertBalance(account, "1027080");
    assertThat(statusOf(contract)).isEqualTo(ContractStatus.MATURED);
  }

  @Test
  void 가입한_뒤_상품을_바꾸고_판매를_중지해도_만기_이자는_가입할_때의_조건이다() throws Exception {
    Account account = saveAccount(saveCustomer());
    saveMaturedContract("SAV-FIXED", "0.0320", account, "1000000", "2017-01-01");
    changeProduct("SAV-FIXED", "0.0100", 6);

    assertThat(launch("2017-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertBalance(account, "1027080");
  }

  @Test
  void 이전_버전이_조건_없이_넣은_계약은_지급할_때의_상품_조건을_쓴다() throws Exception {
    Account account = saveAccount(saveCustomer());
    ProductContract contract =
        saveMaturedContract("SAV-LEGACY", "0.0320", account, "1000000", "2016-01-01");
    jdbcTemplate.update(
        "update product_contracts set interest_rate = null, contract_period_months = null,"
            + " early_termination_rule = null where contract_id = ?",
        contract.getContractId());
    changeProduct("SAV-LEGACY", "0.0100", 6);

    assertThat(launch("2016-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertBalance(account, "1004230");
  }

  @Test
  void 지급한_내역을_계약마다_하나씩_남기고_이자는_세후로_입금한다() throws Exception {
    Account account = saveAccount(saveCustomer());
    ProductContract taxed =
        saveMaturedContract("SAV-TAX", "0.0320", account, "1000000", "2015-01-01");
    ProductContract untaxed =
        saveMaturedContract("SAV-NO-TAX", "0.0320", account, "2000", "2015-01-01");
    ProductContract noInterest =
        saveMaturedContract("SAV-NO-INT", "0.0320", account, "10", "2015-01-01");

    assertThat(launch("2015-01-02")).isEqualTo(BatchStatus.COMPLETED);
    assertThat(launch("2015-01-03")).isEqualTo(BatchStatus.COMPLETED);

    assertThat(payoutsOf(taxed))
        .containsExactly(
            "MATURITY 1000000.00 0.032000 365 32000.00 4480.00 440.00 PRINCIPAL INTEREST");
    assertThat(payoutsOf(untaxed))
        .containsExactly("MATURITY 2000.00 0.032000 365 64.00 0.00 0.00 PRINCIPAL INTEREST");
    assertThat(payoutsOf(noInterest))
        .containsExactly("MATURITY 10.00 0.032000 365 0.00 0.00 0.00 PRINCIPAL");
    assertBalance(account, "1029154");
    assertThat(bankEntriesOf(taxed))
        .containsExactly(
            "INTEREST_EXPENSE DEBIT 32000.00",
            "TIME_DEPOSIT DEBIT 1000000.00",
            "WITHHOLDING_TAX CREDIT 4920.00");
    assertThat(bankEntriesOf(untaxed))
        .containsExactly("INTEREST_EXPENSE DEBIT 64.00", "TIME_DEPOSIT DEBIT 2000.00");
  }

  @Test
  void 가입금이_빠지지_않은_계약은_보류하고_경고하며_같은_청크의_다른_계약은_지급한다(CapturedOutput output) throws Exception {
    Account account = saveAccount(saveCustomer());
    ProductContract unpaid =
        saveMaturedContract("SAV-HOLD-A", "0.0320", account, "1000000", "2014-01-01");
    ProductContract otherAmount =
        saveMaturedContract("SAV-HOLD-B", "0.0320", account, "1000000", "2014-01-01");
    ProductContract previousVersion =
        saveMaturedContract("SAV-HOLD-C", "0.0320", account, "1000000", "2014-01-01");
    jdbcTemplate.update(
        "delete from transactions where idempotency_key = ?",
        "SUBSCRIBE-" + unpaid.getContractId());
    // 이전 버전은 가입을 출금으로 적었다. 금액이 다르면 고객이 같은 키로 보낸 다른 출금이다.
    jdbcTemplate.update(
        "update transactions set transaction_type = 'WITHDRAWAL', amount = 1 where idempotency_key = ?",
        "SUBSCRIBE-" + otherAmount.getContractId());
    jdbcTemplate.update(
        "update transactions set transaction_type = 'WITHDRAWAL' where idempotency_key = ?",
        "SUBSCRIBE-" + previousVersion.getContractId());

    assertThat(launch("2014-01-02")).isEqualTo(BatchStatus.COMPLETED);

    assertThat(List.of(unpaid, otherAmount))
        .allSatisfy(
            contract -> {
              assertThat(statusOf(contract)).isEqualTo(ContractStatus.ACTIVE);
              assertThat(payoutsOf(contract)).isEmpty();
              assertThat(output.getOut())
                  .containsOnlyOnce(
                      "만기 지급 보류: 가입금이 계좌에서 빠지지 않아 운영자 확인이 필요합니다. contractId="
                          + contract.getContractId()
                          + ",");
            });
    assertThat(statusOf(previousVersion)).isEqualTo(ContractStatus.MATURED);
    assertBalance(account, "1027080");
  }

  /** "종류 원금 금리 날수 세전이자 소득세 지방소득세 거래". 비어 있는 값은 빠진다. */
  private List<String> payoutsOf(ProductContract contract) {
    return jdbcTemplate.queryForList(
        """
        select concat_ws(' ', payout_type, principal, applied_rate, held_days, gross_interest, income_tax,
            local_income_tax,
            (select 'PRINCIPAL' from transactions where transaction_id = principal_transaction_id
                and idempotency_key = 'PRINCIPAL-' || contract_id),
            (select 'INTEREST' from transactions where transaction_id = interest_transaction_id
                and idempotency_key = 'INTEREST-' || contract_id))
        from contract_payouts where contract_id = ?
        """,
        String.class,
        contract.getContractId());
  }

  private List<String> bankEntriesOf(ProductContract contract) {
    return jdbcTemplate.queryForList(
        """
        select concat_ws(' ', gl.account_code, gl.entry_type, gl.amount)
        from gl_entries gl join contract_payouts p
            on gl.transaction_id in (p.principal_transaction_id, p.interest_transaction_id)
        where p.contract_id = ? order by 1
        """,
        String.class,
        contract.getContractId());
  }

  private void changeProduct(String productCode, String rate, int months) {
    jdbcTemplate.update(
        "update products set interest_rate = ?::numeric, contract_period_months = ?, status = 'DISCONTINUED'"
            + " where product_code = ?",
        rate,
        months,
        productCode);
  }

  // JobExecution을 돌려주는 메서드는 Spring Batch 테스트 도구가 스스로 불러 버려, 상태만 돌려준다.
  // 운영 컨테이너의 시간대는 UTC다. 다음 날 아침에 만기되는 계약을 하루 먼저 지급하면 안 된다.
  @ParameterizedTest
  @CsvSource({"UTC, 2019-03-10", "Asia/Seoul, 2019-06-10"})
  void 만기_판정은_서버_시간대와_관계없이_한국_시각의_하루다(String zone, LocalDate day) throws Exception {
    Account account = saveAccount(saveCustomer());
    Product product = saveProduct("SAV-TZ-" + zone.charAt(0), new BigDecimal("0.0320"), 12);
    LocalDate next = day.plusDays(1);
    List<ProductContract> paid =
        Stream.of(
                day.minusDays(3) + "T12:00:00+09:00", // 이전에 밀린 만기
                day + "T00:00:00+09:00",
                day + "T23:59:59.999999+09:00")
            .map(maturityAt -> saveContractMaturingAt(product, account, maturityAt))
            .toList();
    List<ProductContract> notYet =
        Stream.of(next + "T00:00:00+09:00", next + "T08:59:00+09:00")
            .map(maturityAt -> saveContractMaturingAt(product, account, maturityAt))
            .toList();

    TimeZone original = TimeZone.getDefault();
    TimeZone.setDefault(TimeZone.getTimeZone(zone));
    try {
      assertThat(launch(day.toString())).isEqualTo(BatchStatus.COMPLETED);
    } finally {
      TimeZone.setDefault(original);
    }

    assertThat(paid).extracting(this::statusOf).containsOnly(ContractStatus.MATURED);
    assertThat(notYet).extracting(this::statusOf).containsOnly(ContractStatus.ACTIVE);
    assertBalance(account, "3081240");
  }

  private ProductContract saveContractMaturingAt(
      Product product, Account account, String maturityAt) {
    return saveContract(
        account.getCustomerId(),
        product.getProductCode(),
        account.getAccountId(),
        new BigDecimal("1000000"),
        OffsetDateTime.parse(maturityAt));
  }

  private BatchStatus launch(String runDate) throws Exception {
    return jobLauncherTestUtils
        .launchJob(new JobParametersBuilder().addString("runDate", runDate).toJobParameters())
        .getStatus();
  }

  private ProductContract saveMaturedContract(
      String productCode, String rate, Account account, String amount, String maturityDate) {
    Product product = saveProduct(productCode, new BigDecimal(rate), 12);
    return saveContract(
        account.getCustomerId(),
        product.getProductCode(),
        account.getAccountId(),
        new BigDecimal(amount),
        OffsetDateTime.parse(maturityDate + "T00:00:00+09:00"));
  }

  private ContractStatus statusOf(ProductContract contract) {
    return productContractRepository.findById(contract.getContractId()).orElseThrow().getStatus();
  }

  private List<String> ledgerOf(Account account) {
    return jdbcTemplate.queryForList(
        """
        select t.transaction_type || ':' || t.idempotency_key || ':' || l.entry_type || ':' || l.amount
        from ledger_entries l join transactions t using (transaction_id)
        where l.account_id = ? and t.status = 'COMPLETED' order by l.entry_id
        """,
        String.class,
        account.getAccountId());
  }

  /** 캐시 잔액이 기대값이고, 원장의 대변 합 - 차변 합과도 같은지 본다. */
  private void assertBalance(Account account, String expected) {
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo(expected);
    assertThat(
            jdbcTemplate.queryForObject(
                "select coalesce(sum(case entry_type when 'CREDIT' then amount else -amount end), 0)"
                    + " from ledger_entries where account_id = ?",
                BigDecimal.class,
                account.getAccountId()))
        .isEqualByComparingTo(expected);
  }

  private Product saveProduct(
      String productCode, BigDecimal interestRate, int contractPeriodMonths) {
    return productRepository.saveAndFlush(
        new Product(
            productCode,
            "정기예금 " + contractPeriodMonths + "개월",
            interestRate,
            new BigDecimal("10000.00"),
            contractPeriodMonths,
            ProductStatus.ON_SALE));
  }

  private ProductContract saveContract(
      Long customerId,
      String productCode,
      Long accountId,
      BigDecimal subscriptionAmount,
      OffsetDateTime maturityAt) {
    ProductContract contract =
        productContractRepository.saveAndFlush(
            new ProductContract(
                customerId,
                productRepository.findById(productCode).orElseThrow(),
                accountId,
                subscriptionAmount,
                maturityAt.minusMonths(12),
                maturityAt,
                null));
    // 가입 출금 거래가 없는 계약은 지급을 보류한다. 잔액은 보지 않으므로 거래만 남긴다.
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('SUBSCRIPTION', ?, ?, ?, 'COMPLETED')",
        accountId,
        subscriptionAmount,
        "SUBSCRIBE-" + contract.getContractId());
    return contract;
  }

  private Long saveCustomer() {
    Customer customer =
        new Customer(
            "정민성",
            "batch-user-" + System.nanoTime(),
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
            new BigDecimal("0.00"),
            new BigDecimal("0.00"),
            OffsetDateTime.now());
    return accountRepository.saveAndFlush(account);
  }
}
