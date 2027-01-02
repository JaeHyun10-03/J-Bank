package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.batch.closing.DailyClosingService;
import com.jbank.batch.closing.DailyClosingTasklet;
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
import com.jbank.product.service.ContractPayoutService;
import com.jbank.product.service.ProductService;
import com.jbank.transfer.service.CreditApplier;
import com.jbank.transfer.service.DepositService;
import com.jbank.transfer.service.TransferService;
import com.jbank.transfer.service.WithdrawalService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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
  @Autowired protected ProductRepository productRepository;
  @Autowired protected ProductContractRepository productContractRepository;
  @Autowired protected DepositService depositService;
  @Autowired protected WithdrawalService withdrawalService;
  @Autowired protected TransferService transferService;
  @Autowired protected ProductService productService;
  @Autowired protected ContractPayoutService payoutService;
  @Autowired protected CreditApplier creditApplier;
  @Autowired protected JobLauncher jobLauncher;
  @Autowired protected DailyClosingService closingService;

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
                key(),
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

  /** 만기 전에 해지한다. 가입한 날이라 이자는 없다. */
  protected void terminate(Account account, Long contractId, String amount) {
    payoutService.terminate(contractId, new BigDecimal(amount), key(), account.getCustomerId());
  }

  /** 예전 만기 배치가 이자만 주고 끝낸 계약으로 만든다. 기초잔액에는 그 원금이 정기예금이 아니라 미지급금에 있다. */
  protected void leaveUnpaid(Long contractId) {
    jdbc.update(
        "update product_contracts set status = 'MATURED' where contract_id = ?", contractId);
  }

  protected void receiveUnpaid(Account receiver, Long contractId) {
    payoutService.receiveUnpaid(
        contractId, receiver.getAccountNumber(), key(), receiver.getCustomerId());
  }

  protected Long saveContract(Account account, String amount) {
    return productContractRepository
        .save(
            new ProductContract(
                account.getCustomerId(),
                productRepository.findById(PRODUCT).orElseThrow(),
                account.getAccountId(),
                new BigDecimal(amount),
                OffsetDateTime.now().minusYears(1),
                OffsetDateTime.now().plusYears(1),
                null))
        .getContractId();
  }

  /** 거래와 마감을 모두 지우고, 잔액이 0원인 기초잔액을 정한 시각에 만든다. 마이그레이션이 만든 기초잔액은 지금 시각이라 지난 날을 마감할 수 없다. */
  protected void resetBooks(String openingAt) {
    jdbc.execute("truncate transactions, product_contracts, daily_closings cascade");
    jdbc.update(
        """
        with opening as (
            insert into daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
            values ('OPENING', (?::timestamptz at time zone 'Asia/Seoul')::date, 'CLOSED', ?::timestamptz,
                pg_current_snapshot(), ?::timestamptz)
            returning closing_id)
        insert into daily_closing_balances
        select closing_id, account, 0, 0, 0, 0 from opening, unnest(array['CASH', 'DEMAND_DEPOSIT',
            'TRANSFER_CLEARING', 'TIME_DEPOSIT', 'INTEREST_EXPENSE', 'UNPAID_PRINCIPAL', 'RETAINED_EARNINGS',
            'SUSPENSE']) account
        """,
        openingAt,
        openingAt,
        openingAt);
  }

  /** 거래를 만들고 그 거래가 남긴 기록의 시각을 정한 시각으로 옮긴다. */
  protected void at(String time, Runnable action) {
    Long transactionId = maxId("transactions", "transaction_id");
    Long ledgerId = maxId("ledger_entries", "entry_id");
    Long glId = maxId("gl_entries", "gl_entry_id");
    List<Long> unapplied =
        jdbc.queryForList(
            "select pending_credit_id from pending_credits where applied_at is null", Long.class);
    action.run();
    jdbc.update(
        "update transactions set processed_at = ?::timestamptz where transaction_id > ?",
        time,
        transactionId);
    jdbc.update(
        "update ledger_entries set occurred_at = ?::timestamptz where entry_id > ?",
        time,
        ledgerId);
    jdbc.update(
        "update gl_entries set occurred_at = ?::timestamptz where gl_entry_id > ?", time, glId);
    unapplied.forEach(
        id ->
            jdbc.update(
                "update pending_credits set applied_at = ?::timestamptz"
                    + " where pending_credit_id = ? and applied_at is not null",
                time,
                id));
  }

  private Long maxId(String table, String column) {
    return jdbc.queryForObject(
        "select coalesce(max(%s), 0) from %s".formatted(column, table), Long.class);
  }

  /** 기준일까지 마감한다. 막히면 배치처럼 예외가 난다. */
  protected void closeUntil(String date) {
    new DailyClosingTasklet(closingService, LocalDate.parse(date), Clock.systemUTC())
        .execute(null, null);
  }

  /** 계정별 "차변/대변/잔액". 움직임도 잔액도 없는 계정은 뺀다. */
  protected Map<String, String> closingOf(String date) {
    Map<String, String> balances = new TreeMap<>();
    jdbc.query(
        """
        select account_code, debit_total, credit_total, closing_balance
        from daily_closing_balances join daily_closings using (closing_id)
        where closing_type = 'DAILY' and closing_date = ?::date
          and (debit_total <> 0 or credit_total <> 0 or closing_balance <> 0)
        """,
        row -> {
          balances.put(
              row.getString(1),
              "%s/%s/%s"
                  .formatted(
                      row.getBigDecimal(2).toBigInteger(),
                      row.getBigDecimal(3).toBigInteger(),
                      row.getBigDecimal(4).toBigInteger()));
        },
        date);
    return balances;
  }

  /** "날짜 상태 이유 어긋난건수 늦은건수". 기초잔액은 뺀다. */
  protected List<String> closings() {
    return jdbc.queryForList(
        "select concat_ws(' ', closing_date, status, blocked_reason, mismatch_count, late_entry_count)"
            + " from daily_closings where closing_type = 'DAILY' order by closing_date",
        String.class);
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
