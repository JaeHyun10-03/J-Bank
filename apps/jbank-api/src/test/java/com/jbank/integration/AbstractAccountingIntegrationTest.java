package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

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
import com.jbank.ledger.repository.GlEntryRepository;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.service.ProductService;
import com.jbank.transfer.service.CreditApplier;
import com.jbank.transfer.service.DepositService;
import com.jbank.transfer.service.TransferService;
import com.jbank.transfer.service.WithdrawalService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 실제 서비스로 거래를 만들어 회계 기록과 마감을 확인하는 시험의 공통 준비. 시험 클래스끼리 DB를 함께 쓴다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
// 입금 반영 워커는 끄고, 반영이 필요하면 테스트가 반영 서비스를 직접 부른다(ADR 0012).
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
abstract class AbstractAccountingIntegrationTest {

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

  static final String PRODUCT = "GL-TEST";

  @Autowired protected JdbcTemplate jdbc;
  @Autowired protected AccountRepository accountRepository;
  @Autowired protected CustomerRepository customerRepository;
  @Autowired protected ProductContractRepository productContractRepository;
  @Autowired protected DepositService depositService;
  @Autowired protected WithdrawalService withdrawalService;
  @Autowired protected TransferService transferService;
  @Autowired protected ProductService productService;
  @Autowired protected CreditApplier creditApplier;
  @Autowired protected JobLauncher jobLauncher;
  @MockitoSpyBean protected GlEntryRepository glEntryRepository;

  @Autowired
  @Qualifier("interestMaturityJob")
  private Job interestMaturityJob;

  @BeforeEach
  void prepareProduct() {
    jdbc.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount,"
            + " contract_period_months) values (?, '정기예금', 0.03, 1, 12) on conflict do nothing",
        PRODUCT);
  }

  protected void deposit(Account account, String amount) {
    depositService.deposit(
        account.getAccountId(), new BigDecimal(amount), key(), account.getCustomerId());
  }

  protected void withdraw(Account account, String amount) {
    withdrawalService.withdraw(
        account.getAccountId(), new BigDecimal(amount), key(), account.getCustomerId());
  }

  protected Long subscribe(Account account, String amount) {
    return Long.valueOf(
        productService
            .subscribe(
                PRODUCT,
                new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal(amount)),
                account.getCustomerId())
            .contractNumber());
  }

  /** 보낸 계좌에서만 빠진 상태다. 받는 계좌에는 {@link #apply}가 넣는다. */
  protected Long transfer(Account from, Account to, String amount) {
    return Long.valueOf(
        transferService
            .transfer(
                from.getAccountNumber(),
                to.getAccountNumber(),
                new BigDecimal(amount),
                key(),
                null,
                from.getCustomerId())
            .transactionId());
  }

  protected void apply(Account to) {
    assertThat(creditApplier.applyForAccount(to.getAccountId())).isPositive();
  }

  /** 만기가 지난 계약을 만들고 실제 만기 배치로 원금과 이자를 지급한다. */
  protected void payMaturity(Long contractId) throws Exception {
    jdbc.update(
        "update product_contracts set maturity_at = now() - interval '1 day' where contract_id = ?",
        contractId);
    JobExecution execution =
        jobLauncher.run(
            interestMaturityJob,
            new JobParametersBuilder()
                .addString("runDate", LocalDate.now().toString())
                .addLong("unique", System.nanoTime())
                .toJobParameters());
    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
  }

  protected Long saveContract(Account account, String amount) {
    return productContractRepository
        .save(
            new ProductContract(
                account.getCustomerId(),
                PRODUCT,
                account.getAccountId(),
                new BigDecimal(amount),
                OffsetDateTime.now().minusYears(1),
                OffsetDateTime.now().plusYears(1),
                ContractStatus.ACTIVE))
        .getContractId();
  }

  protected static String key() {
    return UUID.randomUUID().toString();
  }

  protected Account saveAccount() {
    String unique = UUID.randomUUID().toString();
    Long customerId =
        customerRepository
            .saveAndFlush(
                new Customer(
                    "정민성",
                    "gl-" + unique,
                    "hash",
                    "900101-1234567",
                    "hash-" + unique,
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
                    CustomerStatus.ACTIVE))
            .getCustomerId();
    return accountRepository.saveAndFlush(
        new Account(
            "110-" + unique.substring(0, 14),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            BigDecimal.ZERO,
            BigDecimal.ZERO,
            OffsetDateTime.now()));
  }
}
