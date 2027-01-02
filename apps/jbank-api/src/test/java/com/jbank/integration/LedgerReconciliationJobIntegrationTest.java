package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.batch.reconciliation.LedgerReconciliationTasklet;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.repository.LedgerEntryRepository;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.repository.TransactionRepository;
import com.jbank.transfer.service.CreditApplier;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;

/** 원장 정합성 대사 배치 잡(구현계획 W5)이 불일치를 정확히 로그로 잡아내는지 검증한다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
// 입금 반영 워커는 끄고, 반영이 필요하면 테스트가 반영 서비스를 직접 부른다(ADR 0012).
@TestPropertySource(
    properties = {
      "jbank.transfer.credit-worker.enabled=false",
      "jbank.scheduled-transfer.worker.enabled=false"
    })
@SpringBatchTest
class LedgerReconciliationJobIntegrationTest {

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
  @Qualifier("ledgerReconciliationJob")
  private Job ledgerReconciliationJob;

  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountRepository accountRepository;
  @Autowired private TransactionRepository transactionRepository;
  @MockitoSpyBean private LedgerEntryRepository ledgerEntryRepository;
  @Autowired private CreditApplier creditApplier;
  @Autowired private RedissonClient redissonClient;
  @Autowired private JdbcTemplate jdbcTemplate;

  private ListAppender<ILoggingEvent> appender;

  @BeforeEach
  void setUp() {
    jobLauncherTestUtils.setJob(ledgerReconciliationJob);
    // 대사는 전체 원장을 본다. 앞 시험이 일부러 어긋나게 남긴 자료가 결과를 바꾸지 않게 비운다.
    jdbcTemplate.execute(
        "truncate reconciliation_mismatches, reconciliation_runs, pending_credits, ledger_entries, transactions, accounts cascade");
    appender = new ListAppender<>();
    appender.start();
    ((Logger) LoggerFactory.getLogger(LedgerReconciliationTasklet.class)).addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    ((Logger) LoggerFactory.getLogger(LedgerReconciliationTasklet.class)).detachAppender(appender);
  }

  @Test
  void 캐시_잔액과_원장_합산이_일치하면_불일치_로그가_없다() throws Exception {
    Long customerId = saveCustomer();
    saveAccount(customerId, BigDecimal.ZERO);

    JobExecution execution =
        jobLauncherTestUtils.launchJob(
            new JobParametersBuilder().addString("runDate", "2026-08-12").toJobParameters());

    assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
  }

  @Test
  void 계좌_캐시_잔액이_원장_합산과_다르면_불일치를_로그로_남긴다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, new BigDecimal("500.00"));

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-13").toJobParameters());

    assertThat(appender.list)
        .anyMatch(
            event ->
                event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("계좌 잔액 불일치")
                    && event.getFormattedMessage().contains("accountId=" + account.getAccountId()));
  }

  @Test
  void 같은_기준일로_두번_실행하면_두번째_실행을_막는다() throws Exception {
    Long customerId = saveCustomer();
    saveAccount(customerId, BigDecimal.ZERO);

    JobParameters parameters =
        new JobParametersBuilder().addString("runDate", "2026-08-15").toJobParameters();
    jobLauncherTestUtils.launchJob(parameters);

    assertThatThrownBy(
            () ->
                jobLauncherTestUtils
                    .getJobLauncher()
                    .run(jobLauncherTestUtils.getJob(), parameters))
        .isInstanceOf(JobInstanceAlreadyCompleteException.class);
  }

  // 운영의 cron은 인자 없이 잡을 실행한다. 성공한 스텝을 건너뛰면 첫날 이후로는 아무것도 검사하지 않는다.
  @Test
  void 인자_없이_연달아_실행해도_매번_검사한다() throws Exception {
    JobLauncher launcher = jobLauncherTestUtils.getJobLauncher();
    JobExecution first = launcher.run(ledgerReconciliationJob, new JobParameters());
    Account account = saveAccount(saveCustomer(), new BigDecimal("500.00"));
    JobExecution second = launcher.run(ledgerReconciliationJob, new JobParameters());

    assertThat(List.of(first, second))
        .allSatisfy(
            execution -> {
              assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
              assertThat(execution.getExitStatus().getExitCode()).isEqualTo("COMPLETED");
              assertThat(execution.getStepExecutions()).hasSize(1);
            });
    assertThat(appender.list)
        .filteredOn(event -> event.getFormattedMessage().startsWith("원장 정합성 대사 완료"))
        .hasSize(2);
    assertThat(appender.list)
        .anyMatch(
            event ->
                event
                    .getFormattedMessage()
                    .contains("계좌 잔액 불일치: accountId=" + account.getAccountId()));
  }

  @Test
  void 실행마다_결과를_한_건_저장한다() throws Exception {
    Long customerId = saveCustomer();
    Account good = saveAccount(customerId, new BigDecimal("900.00"));
    Account bad = saveAccount(customerId, new BigDecimal("105.00"));
    record(TransactionType.DEPOSIT, null, good, "1000.00");
    record(TransactionType.TRANSFER, good, bad, "100.00");
    JobLauncher launcher = jobLauncherTestUtils.getJobLauncher();
    OffsetDateTime before = OffsetDateTime.now();

    launcher.run(ledgerReconciliationJob, new JobParameters());
    launcher.run(ledgerReconciliationJob, new JobParameters());

    List<Long> runIds =
        jdbcTemplate.queryForList(
            "select run_id from reconciliation_runs order by run_id", Long.class);
    assertThat(runIds).hasSize(2);
    Map<String, Object> run =
        jdbcTemplate.queryForMap(
            "select * from reconciliation_runs where run_id = ?", runIds.getLast());
    assertThat(run)
        .containsEntry("checked_accounts", 2)
        .containsEntry("mismatched_accounts", 1)
        .containsEntry("transfer_debit_total", new BigDecimal("100.00"))
        .containsEntry("transfer_credit_total", new BigDecimal("100.00"))
        .containsEntry("unapplied_credit_total", new BigDecimal("0.00"))
        .containsEntry("transfer_balanced", true)
        .containsEntry("stale_credit_count", 0L);
    assertThat(((Timestamp) run.get("finished_at")).toInstant())
        .isBetween(before.toInstant(), OffsetDateTime.now().toInstant());
    assertThat(
            jdbcTemplate.queryForList(
                "select account_id || ':' || cached_balance || ':' || ledger_balance"
                    + " from reconciliation_mismatches where run_id = ?",
                String.class,
                runIds.getLast()))
        .containsExactly(bad.getAccountId() + ":105.00:100.00");
  }

  @Test
  void 어긋난_계좌가_많으면_번호_순으로_100건만_담고_건수는_전체를_적는다() throws Exception {
    Long customerId = saveCustomer();
    List<Long> accountIds =
        IntStream.range(0, 101)
            .mapToObj(i -> saveAccount(customerId, new BigDecimal("1.00")).getAccountId())
            .toList();

    jobLauncherTestUtils.getJobLauncher().run(ledgerReconciliationJob, new JobParameters());

    assertThat(
            jdbcTemplate.queryForObject(
                "select mismatched_accounts from reconciliation_runs", Integer.class))
        .isEqualTo(101);
    assertThat(
            jdbcTemplate.queryForList(
                "select account_id from reconciliation_mismatches order by account_id", Long.class))
        .isEqualTo(accountIds.subList(0, 100));
  }

  @Test
  void 결과를_저장하지_못하면_잡이_실패하고_결과도_남지_않는다() throws Exception {
    saveAccount(saveCustomer(), new BigDecimal("1.00"));
    // 어긋난 계좌를 넣는 순간 실패시킨다. 먼저 들어간 결과 행도 함께 되돌아가야 한다.
    jdbcTemplate.execute(
        "alter table reconciliation_mismatches add constraint force_failure check (account_id < 0)");
    BatchStatus status;
    try {
      status =
          jobLauncherTestUtils
              .getJobLauncher()
              .run(ledgerReconciliationJob, new JobParameters())
              .getStatus();
    } finally {
      jdbcTemplate.execute("alter table reconciliation_mismatches drop constraint force_failure");
    }

    assertThat(status).isEqualTo(BatchStatus.FAILED);
    assertThat(jdbcTemplate.queryForObject("select count(*) from reconciliation_runs", Long.class))
        .isZero();
  }

  @Test
  void 입금_출금_이자가_섞인_정상_장부에서는_불일치가_없다() throws Exception {
    Long customerId = saveCustomer();
    Account a = saveAccount(customerId, new BigDecimal("650.00"));
    Account b = saveAccount(customerId, new BigDecimal("105.00"));
    record(TransactionType.DEPOSIT, null, a, "1000.00");
    record(TransactionType.WITHDRAWAL, a, null, "250.00");
    record(TransactionType.TRANSFER, a, b, "100.00");
    record(TransactionType.INTEREST, null, b, "5.00");

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-19").toJobParameters());

    assertThat(appender.list).noneMatch(event -> event.getLevel() == Level.WARN);
  }

  @Test
  void 이체의_한쪽_원장이_빠지면_입금_출금이_섞여_있어도_찾는다() throws Exception {
    Long customerId = saveCustomer();
    Account a = saveAccount(customerId, new BigDecimal("900.00"));
    Account b = saveAccount(customerId, BigDecimal.ZERO);
    record(TransactionType.DEPOSIT, null, a, "1000.00");
    Transaction transfer =
        saveTransaction(TransactionType.TRANSFER, a, b, new BigDecimal("100.00"));
    saveLedgerEntry(a, transfer, EntryType.DEBIT, new BigDecimal("100.00"));

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-20").toJobParameters());

    assertThat(appender.list)
        .filteredOn(event -> event.getLevel() == Level.WARN)
        .extracting(ILoggingEvent::getFormattedMessage)
        .containsExactly(
            "이체 차변/대변 합 불일치: 차변합=100.00, 대변합=0, 미반영입금=0",
            // 입금 대기가 없어 이체 미결제로도 잡히지 않는다.
            "전체 차변/대변 합 불일치: 차변합=1100.00, 대변합=1000.00");
  }

  /** 거래와 그 원장을 함께 남긴다. 보낸 계좌가 있으면 차변, 받은 계좌가 있으면 대변이다. */
  private void record(TransactionType type, Account from, Account to, String amount) {
    BigDecimal value = new BigDecimal(amount);
    Transaction transaction = saveTransaction(type, from, to, value);
    if (from != null) {
      saveLedgerEntry(from, transaction, EntryType.DEBIT, value);
    }
    if (to != null) {
      saveLedgerEntry(to, transaction, EntryType.CREDIT, value);
    }
    if (type == TransactionType.TRANSFER) {
      jdbcTemplate.update(
          "insert into pending_credits (transaction_id, account_id, amount, applied_at) values (?, ?, ?, now())",
          transaction.getTransactionId(),
          to.getAccountId(),
          value);
    } else {
      // 은행 쪽 기록은 고객 원장과 반대편이다.
      jdbcTemplate.update(
          "insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)"
              + " values (?, ?, ?, ?, now())",
          transaction.getTransactionId(),
          type == TransactionType.INTEREST ? "INTEREST_EXPENSE" : "CASH",
          from == null ? "DEBIT" : "CREDIT",
          value);
    }
  }

  @Test
  void 이체의_차변_대변_합이_다르면_불일치를_로그로_남긴다() throws Exception {
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, new BigDecimal("700.00"));
    Transaction transaction = saveCompletedTransaction(null, account, new BigDecimal("700.00"));
    saveLedgerEntry(account, transaction, EntryType.CREDIT, new BigDecimal("700.00"));

    jobLauncherTestUtils.launchJob(
        new JobParametersBuilder().addString("runDate", "2026-08-14").toJobParameters());

    assertThat(appender.list)
        .anyMatch(
            event ->
                event.getLevel() == Level.WARN
                    && event.getFormattedMessage().contains("이체 차변/대변 합 불일치"));
  }

  @Test
  void 다른_실행이_이미_락을_잡고_있으면_스텝을_실행하지_않고_실패한다() throws Exception {
    Long customerId = saveCustomer();
    saveAccount(customerId, BigDecimal.ZERO);

    // Redisson 락은 (락 이름, 스레드 ID) 기준 재진입이 가능하다 — 테스트 스레드에서
    // 바로 lock()을 걸면 잡 내부의 tryLock도 "같은 스레드"로 인식돼 재진입 성공해
    // 버린다. 실제 다른 실행 인스턴스를 흉내내려면 별도 스레드에서 락을 잡아야 한다.
    ExecutorService lockHolder = Executors.newSingleThreadExecutor();
    CountDownLatch locked = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try {
      lockHolder.submit(
          () -> {
            RLock lock = redissonClient.getLock("batch-job-lock:ledgerReconciliationJob");
            lock.lock();
            locked.countDown();
            try {
              release.await();
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            } finally {
              lock.unlock();
            }
          });
      locked.await();

      JobExecution execution =
          jobLauncherTestUtils.launchJob(
              new JobParametersBuilder().addString("runDate", "2026-08-17").toJobParameters());

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
      assertThat(execution.getStepExecutions()).isEmpty();
    } finally {
      release.countDown();
      lockHolder.shutdown();
    }
  }

  @Test
  void 일분_넘게_반영되지_않은_입금이_있으면_경고한다() throws Exception {
    Long customerId = saveCustomer();
    Account to = saveAccount(customerId, BigDecimal.ZERO);
    Transaction transaction = saveCompletedTransaction(null, to, new BigDecimal("100.00"));
    jdbcTemplate.update(
        "insert into pending_credits (transaction_id, account_id, amount, created_at) "
            + "values (?, ?, 100.00, clock_timestamp() - interval '2 minutes')",
        transaction.getTransactionId(),
        to.getAccountId());
    try {
      jobLauncherTestUtils.launchJob(
          new JobParametersBuilder().addString("runDate", "2026-08-16").toJobParameters());

      assertThat(appender.list)
          .anyMatch(
              event ->
                  event.getLevel() == Level.WARN
                      && event.getFormattedMessage().contains("1분 넘게 반영되지 않은 입금 대기: 1건"));
    } finally {
      jdbcTemplate.update("delete from pending_credits where account_id = ?", to.getAccountId());
    }
  }

  @Test
  void 대사_도중_입금이_반영돼도_계좌_불일치로_오탐하지_않는다() throws Exception {
    Long customerId = saveCustomer();
    Account from = saveAccount(customerId, BigDecimal.ZERO);
    Account to = saveAccount(customerId, BigDecimal.ZERO);
    Transaction transaction = saveCompletedTransaction(from, to, new BigDecimal("100.00"));
    jdbcTemplate.update(
        "insert into pending_credits (transaction_id, account_id, amount) values (?, ?, 100.00)",
        transaction.getTransactionId(),
        to.getAccountId());

    // 원장 합을 읽은 직후, 잔액 캐시를 읽기 전에 다른 트랜잭션이 반영을 커밋한다. 스텝이 REPEATABLE READ가
    // 아니면 원장 합은 반영 전, 잔액은 반영 후 값을 보게 돼 이 계좌가 불일치로 잡힌다.
    AtomicBoolean applied = new AtomicBoolean();
    doAnswer(
            invocation -> {
              // 리포지터리 스파이는 실제 빈에 위임하는 기본 응답을 쓴다(인터페이스라 callRealMethod 불가).
              Object result =
                  mockingDetails(ledgerEntryRepository)
                      .getMockCreationSettings()
                      .getDefaultAnswer()
                      .answer(invocation);
              if (applied.compareAndSet(false, true)) {
                ExecutorService other = Executors.newSingleThreadExecutor();
                try {
                  other
                      .submit(() -> creditApplier.applyForAccount(to.getAccountId()))
                      .get(30, TimeUnit.SECONDS);
                } finally {
                  other.shutdown();
                }
              }
              return result;
            })
        .when(ledgerEntryRepository)
        .sumBalanceByAccount();
    try {
      JobExecution execution =
          jobLauncherTestUtils.launchJob(
              new JobParametersBuilder().addString("runDate", "2026-08-18").toJobParameters());

      assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
      assertThat(applied).isTrue();
      assertThat(
              accountRepository.findById(to.getAccountId()).orElseThrow().getCurrentBalanceCache())
          .isEqualByComparingTo("100.00");
      assertThat(appender.list)
          .noneMatch(
              event ->
                  event.getFormattedMessage().contains("계좌 잔액 불일치")
                      && event
                          .getFormattedMessage()
                          .contains("accountId=" + to.getAccountId() + ","));
    } finally {
      // 차변 없는 입금이라 전체 차변/대변 식을 깨므로 다른 테스트를 위해 되돌린다.
      jdbcTemplate.update("delete from ledger_entries where account_id = ?", to.getAccountId());
      jdbcTemplate.update("delete from pending_credits where account_id = ?", to.getAccountId());
      jdbcTemplate.update(
          "update accounts set current_balance_cache = 0 where account_id = ?", to.getAccountId());
    }
  }

  private Transaction saveCompletedTransaction(Account from, Account to, BigDecimal amount) {
    return saveTransaction(TransactionType.TRANSFER, from, to, amount);
  }

  private Transaction saveTransaction(
      TransactionType type, Account from, Account to, BigDecimal amount) {
    Transaction transaction =
        new Transaction(
            type,
            from == null ? null : from.getAccountId(),
            to == null ? null : to.getAccountId(),
            amount,
            "RECON-" + System.nanoTime(),
            "정합성 대사 테스트");
    transaction = transactionRepository.save(transaction);
    transaction.complete(OffsetDateTime.now());
    return transactionRepository.save(transaction);
  }

  private void saveLedgerEntry(
      Account account, Transaction transaction, EntryType entryType, BigDecimal amount) {
    ledgerEntryRepository.save(
        new LedgerEntry(
            account.getAccountId(),
            transaction.getTransactionId(),
            entryType,
            amount,
            account.getCurrentBalanceCache(),
            OffsetDateTime.now()));
  }

  private Long saveCustomer() {
    Customer customer =
        new Customer(
            "정민성",
            "recon-user-" + System.nanoTime(),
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

  private Account saveAccount(Long customerId, BigDecimal currentBalanceCache) {
    Account account =
        new Account(
            "110-" + System.nanoTime(),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            currentBalanceCache,
            BigDecimal.ZERO,
            OffsetDateTime.now());
    return accountRepository.saveAndFlush(account);
  }
}
