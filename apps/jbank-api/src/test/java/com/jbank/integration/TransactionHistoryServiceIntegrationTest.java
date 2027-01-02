package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.crypto.HmacKeyHolder;
import com.jbank.common.crypto.PiiEncryptionKeyHolder;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.response.PageResponse;
import com.jbank.ledger.repository.LedgerEntryRepository;
import com.jbank.ledger.service.LedgerPosting;
import com.jbank.transfer.domain.PendingCredit;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.TransactionDirection;
import com.jbank.transfer.dto.TransactionHistoryFilter;
import com.jbank.transfer.dto.TransactionSummaryResponse;
import com.jbank.transfer.dto.TransferResponse;
import com.jbank.transfer.repository.PendingCreditRepository;
import com.jbank.transfer.repository.TransactionRepository;
import com.jbank.transfer.service.CreditApplier;
import com.jbank.transfer.service.DepositService;
import com.jbank.transfer.service.IdempotencyRecovery;
import com.jbank.transfer.service.OtpService;
import com.jbank.transfer.service.TransactionHistoryService;
import com.jbank.transfer.service.TransferLockStrategy;
import com.jbank.transfer.service.TransferService;
import com.jbank.transfer.service.WithdrawalService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.Test;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
  LedgerPosting.class,
  PiiEncryptionKeyHolder.class,
  HmacKeyHolder.class,
  IdempotencyRecovery.class,
  OtpService.class,
  DepositService.class,
  WithdrawalService.class,
  TransferService.class,
  TransferLockStrategy.class,
  TransactionHistoryService.class,
  CreditApplier.class,
  SimpleMeterRegistry.class,
  TransactionHistoryServiceIntegrationTest.RedisTestConfig.class
})
class TransactionHistoryServiceIntegrationTest {

  @Container
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

  @Container
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

  @TestConfiguration
  static class RedisTestConfig {
    @Bean
    RedissonClient redissonClient() {
      Config config = new Config();
      config
          .useSingleServer()
          .setAddress("redis://" + REDIS.getHost() + ":" + REDIS.getMappedPort(6379));
      return Redisson.create(config);
    }
  }

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
  }

  @Autowired private AccountRepository accountRepository;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private TransactionRepository transactionRepository;
  @Autowired private LedgerEntryRepository ledgerEntryRepository;
  @Autowired private DepositService depositService;
  @Autowired private WithdrawalService withdrawalService;
  @Autowired private TransferService transferService;
  @Autowired private TransactionHistoryService transactionHistoryService;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private EntityManager entityManager;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private PendingCreditRepository pendingCreditRepository;
  @Autowired private CreditApplier creditApplier;

  @Test
  void 필터가_없으면_계좌에_관련된_모든_거래를_반환한다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    Account b = saveAccount(new BigDecimal("100000.00"));
    depositService.deposit(
        a.getAccountId(),
        new BigDecimal("1000.00"),
        UUID.randomUUID().toString(),
        a.getCustomerId());
    withdrawalService.withdraw(
        a.getAccountId(),
        new BigDecimal("500.00"),
        UUID.randomUUID().toString(),
        a.getCustomerId());
    transferService.transfer(
        a.getAccountNumber(),
        b.getAccountNumber(),
        new BigDecimal("2000.00"),
        UUID.randomUUID().toString(),
        null,
        a.getCustomerId());

    PageResponse<TransactionSummaryResponse> history =
        transactionHistoryService.getHistory(
            a.getAccountId(), null, null, null, PageRequest.of(0, 20), a.getCustomerId());

    assertThat(history.totalElements()).isEqualTo(3);
  }

  @Test
  void DEPOSIT_필터는_입금만_반환한다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    depositService.deposit(
        a.getAccountId(),
        new BigDecimal("1000.00"),
        UUID.randomUUID().toString(),
        a.getCustomerId());
    withdrawalService.withdraw(
        a.getAccountId(),
        new BigDecimal("500.00"),
        UUID.randomUUID().toString(),
        a.getCustomerId());

    PageResponse<TransactionSummaryResponse> history =
        transactionHistoryService.getHistory(
            a.getAccountId(),
            TransactionHistoryFilter.DEPOSIT,
            null,
            null,
            PageRequest.of(0, 20),
            a.getCustomerId());

    assertThat(history.totalElements()).isEqualTo(1);
    assertThat(history.content().get(0).type()).isEqualTo(TransactionType.DEPOSIT);
  }

  @Test
  void TRANSFER_IN과_OUT은_계좌_기준_방향으로_구분된다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    Account b = saveAccount(new BigDecimal("100000.00"));
    transferService.transfer(
        a.getAccountNumber(),
        b.getAccountNumber(),
        new BigDecimal("2000.00"),
        UUID.randomUUID().toString(),
        null,
        a.getCustomerId());
    creditApplier.applyForAccount(b.getAccountId());

    PageResponse<TransactionSummaryResponse> aOut =
        transactionHistoryService.getHistory(
            a.getAccountId(),
            TransactionHistoryFilter.TRANSFER_OUT,
            null,
            null,
            PageRequest.of(0, 20),
            a.getCustomerId());
    PageResponse<TransactionSummaryResponse> aIn =
        transactionHistoryService.getHistory(
            a.getAccountId(),
            TransactionHistoryFilter.TRANSFER_IN,
            null,
            null,
            PageRequest.of(0, 20),
            a.getCustomerId());
    PageResponse<TransactionSummaryResponse> bIn =
        transactionHistoryService.getHistory(
            b.getAccountId(),
            TransactionHistoryFilter.TRANSFER_IN,
            null,
            null,
            PageRequest.of(0, 20),
            b.getCustomerId());

    assertThat(aOut.totalElements()).isEqualTo(1);
    assertThat(aIn.totalElements()).isEqualTo(0);
    assertThat(bIn.totalElements()).isEqualTo(1);
  }

  @Test
  void 반영_전_이체_입금은_받는_계좌_내역에서_빠지고_반영_후에_보인다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    Account b = saveAccount(new BigDecimal("100000.00"));
    Transaction transfer =
        saveCompleted(
            TransactionType.TRANSFER,
            a.getAccountId(),
            b.getAccountId(),
            new BigDecimal("3000.00"));
    PendingCredit credit =
        pendingCreditRepository.saveAndFlush(
            new PendingCredit(
                transfer.getTransactionId(), b.getAccountId(), new BigDecimal("3000.00")));

    assertThat(historyOf(b).totalElements()).isZero();
    assertThat(historyOf(a).totalElements()).isEqualTo(1); // 보낸 쪽은 바로 보인다

    pendingCreditRepository.markApplied(List.of(credit.getPendingCreditId()));

    assertThat(historyOf(b).totalElements()).isEqualTo(1);
  }

  @Test
  void 방향과_상대방과_거래_뒤_잔액은_조회한_계좌_기준이다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    Account b = saveAccount(new BigDecimal("5000.00"));
    deposit(a, "1000.00");
    withdrawalService.withdraw(
        a.getAccountId(), new BigDecimal("500.00"), key(), a.getCustomerId());
    transfer(a, b, "2000.00");
    creditApplier.applyForAccount(b.getAccountId());

    List<TransactionSummaryResponse> aHistory = historyOf(a).content();
    assertThat(aHistory)
        .extracting(
            TransactionSummaryResponse::type,
            TransactionSummaryResponse::direction,
            TransactionSummaryResponse::counterpartyAccountNumber,
            summary -> summary.balanceAfter().toPlainString())
        .containsExactly(
            tuple(
                TransactionType.TRANSFER,
                TransactionDirection.OUT,
                b.getAccountNumber(),
                "98500.00"),
            tuple(TransactionType.WITHDRAWAL, TransactionDirection.OUT, null, "100500.00"),
            tuple(TransactionType.DEPOSIT, TransactionDirection.IN, null, "101000.00"));
    assertThat(aHistory.get(0).counterpartyName()).isEqualTo("정민성");
    assertThat(aHistory.get(1).counterpartyName()).isNull();

    TransactionSummaryResponse received = historyOf(b).content().get(0);
    assertThat(received.direction()).isEqualTo(TransactionDirection.IN);
    assertThat(received.counterpartyAccountNumber()).isEqualTo(a.getAccountNumber());
    assertThat(received.balanceAfter()).isEqualByComparingTo("7000.00");
  }

  @Test
  void 내_계좌끼리_이체는_보낸_계좌에_출금_받은_계좌에_입금으로_보인다() {
    Account a = saveAccount(new BigDecimal("10000.00"));
    Account b = saveAccount(a.getCustomerId(), BigDecimal.ZERO);
    transfer(a, b, "3000.00");
    creditApplier.applyForAccount(b.getAccountId());

    assertThat(historyOf(a).content())
        .extracting(
            TransactionSummaryResponse::direction,
            TransactionSummaryResponse::counterpartyAccountNumber,
            summary -> summary.balanceAfter().toPlainString())
        .containsExactly(tuple(TransactionDirection.OUT, b.getAccountNumber(), "7000.00"));
    assertThat(historyOf(b).content())
        .extracting(
            TransactionSummaryResponse::direction,
            TransactionSummaryResponse::counterpartyAccountNumber,
            summary -> summary.balanceAfter().toPlainString())
        .containsExactly(tuple(TransactionDirection.IN, a.getAccountNumber(), "3000.00"));
  }

  @Test
  void 출금_조건에는_출금과_상품_가입이_함께_나온다() {
    Account a = saveAccount(new BigDecimal("100000.00"));
    for (TransactionType type : List.of(TransactionType.WITHDRAWAL, TransactionType.SUBSCRIPTION)) {
      saveCompleted(type, a.getAccountId(), null, new BigDecimal("10.00"));
    }
    saveCompleted(TransactionType.DEPOSIT, null, a.getAccountId(), new BigDecimal("10.00"));

    assertThat(
            transactionHistoryService
                .getHistory(
                    a.getAccountId(),
                    TransactionHistoryFilter.WITHDRAWAL,
                    null,
                    null,
                    PageRequest.of(0, 20),
                    a.getCustomerId())
                .content())
        .extracting(TransactionSummaryResponse::type, TransactionSummaryResponse::direction)
        .containsExactly(
            tuple(TransactionType.SUBSCRIPTION, TransactionDirection.OUT),
            tuple(TransactionType.WITHDRAWAL, TransactionDirection.OUT));
  }

  @Test
  void 이자와_만기_원금은_상대방_없는_입금이다() {
    Account a = saveAccount(new BigDecimal("0.00"));
    for (TransactionType type :
        List.of(TransactionType.INTEREST, TransactionType.MATURITY_PRINCIPAL)) {
      saveCompleted(type, null, a.getAccountId(), new BigDecimal("10.00"));
    }

    assertThat(historyOf(a).content())
        .hasSize(2)
        .allSatisfy(
            summary -> {
              assertThat(summary.direction()).isEqualTo(TransactionDirection.IN);
              assertThat(summary.counterpartyName()).isNull();
              assertThat(summary.counterpartyAccountNumber()).isNull();
            });
  }

  @Test
  void 인증_대기와_취소는_상대방은_있고_거래_뒤_잔액은_없다() {
    Account a = saveAccount(new BigDecimal("50000000.00"));
    Account b = saveAccount(BigDecimal.ZERO);
    transfer(a, b, "15000000.00");
    Transaction cancelled =
        transactionRepository
            .findById(Long.valueOf(transfer(a, b, "16000000.00").transactionId()))
            .orElseThrow();
    cancelled.cancel();
    transactionRepository.saveAndFlush(cancelled);

    assertThat(historyOf(a).content())
        .extracting(TransactionSummaryResponse::status)
        .containsExactly(TransactionStatus.CANCELLED, TransactionStatus.PENDING_OTP);
    assertThat(historyOf(a).content())
        .allSatisfy(
            summary -> {
              assertThat(summary.balanceAfter()).isNull();
              assertThat(summary.counterpartyName()).isEqualTo("정민성");
            });
  }

  @Test
  void 보내지_않은_이체는_받는_쪽_내역에_없고_완료되어_반영되면_보인다() {
    Account a = saveAccount(new BigDecimal("50000000.00"));
    Account b = saveAccount(BigDecimal.ZERO);
    Account mine = saveAccount(a.getCustomerId(), BigDecimal.ZERO);
    Transaction waiting = pendingOtp(a, b);
    cancel(pendingOtp(a, b));
    cancel(pendingOtp(a, mine));

    // 내 계좌끼리여도 돈이 오지 않은 계좌에는 보이지 않는다.
    for (Account receiver : List.of(b, mine)) {
      for (TransactionHistoryFilter filter :
          new TransactionHistoryFilter[] {null, TransactionHistoryFilter.TRANSFER_IN}) {
        PageResponse<TransactionSummaryResponse> history = historyOf(receiver, filter);
        assertThat(history.content()).isEmpty();
        assertThat(history.totalElements()).isZero();
      }
    }
    assertThat(historyOf(a).content())
        .extracting(TransactionSummaryResponse::status)
        .containsExactly(
            TransactionStatus.CANCELLED,
            TransactionStatus.CANCELLED,
            TransactionStatus.PENDING_OTP);

    waiting.complete(OffsetDateTime.now());
    transactionRepository.saveAndFlush(waiting);
    PendingCredit credit =
        pendingCreditRepository.saveAndFlush(
            new PendingCredit(
                waiting.getTransactionId(), b.getAccountId(), new BigDecimal("15000000.00")));
    assertThat(historyOf(b).totalElements()).isZero();
    pendingCreditRepository.markApplied(List.of(credit.getPendingCreditId()));
    assertThat(historyOf(b).content())
        .extracting(TransactionSummaryResponse::transactionId, TransactionSummaryResponse::status)
        .containsExactly(
            tuple(String.valueOf(waiting.getTransactionId()), TransactionStatus.COMPLETED));
  }

  @Test
  void 보내지_않은_이체가_섞여도_받는_쪽_페이지에_빠짐과_중복이_없다() {
    Account a = saveAccount(new BigDecimal("100000000.00"));
    Account b = saveAccount(BigDecimal.ZERO);
    List<String> received = new ArrayList<>();
    for (int i = 0; i < 20; i++) {
      if (i % 5 == 0) {
        cancel(pendingOtp(a, b));
      }
      received.add(0, transfer(a, b, "100.00").transactionId());
    }
    creditApplier.applyForAccount(b.getAccountId());

    assertThat(allPages(b, Sort.unsorted())).containsExactlyElementsOf(received);
    assertThat(historyOf(b).totalElements()).isEqualTo(20);
  }

  @Test
  void 남의_계좌는_403이다() {
    Account a = saveAccount(BigDecimal.ZERO);
    Account b = saveAccount(BigDecimal.ZERO);

    assertThatThrownBy(
            () ->
                transactionHistoryService.getHistory(
                    a.getAccountId(), null, null, null, PageRequest.of(0, 20), b.getCustomerId()))
        .isInstanceOfSatisfying(
            AccountException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMMON_003_FORBIDDEN));
  }

  @Test
  void 거래_행을_갱신해도_최신순이고_페이지를_이어_받아도_중복과_누락이_없다() {
    Account a = saveAccount(BigDecimal.ZERO);
    for (int i = 0; i < 25; i++) {
      deposit(a, "100.00");
    }
    List<String> newestFirst =
        jdbcTemplate.queryForList(
            "select transaction_id::text from transactions where to_account_id = ? order by transaction_id desc",
            String.class,
            a.getAccountId());
    // 갱신하면 새 행 버전이 뒤에 쓰여 물리 순서가 바뀐다.
    jdbcTemplate.update(
        "update transactions set memo = 'x' where to_account_id = ? and transaction_id % 3 = 0",
        a.getAccountId());

    assertThat(allPages(a, Sort.unsorted())).containsExactlyElementsOf(newestFirst);
    // 금액이 모두 같아 요청한 정렬만으로는 순서가 정해지지 않는다.
    assertThat(allPages(a, Sort.by("amount").ascending())).containsExactlyElementsOf(newestFirst);
  }

  @Test
  void SQL_수는_내역_건수와_상관없이_일정하다() {
    Account one = saveAccount(new BigDecimal("1000000.00"));
    Account many = saveAccount(new BigDecimal("1000000.00"));
    transfer(one, saveAccount(BigDecimal.ZERO), "100.00");
    for (int i = 0; i < 100; i++) {
      transfer(many, saveAccount(BigDecimal.ZERO), "100.00");
    }

    long forOne = countSql(() -> assertThat(historyOf(one, 200).content()).hasSize(1));
    long forMany = countSql(() -> assertThat(historyOf(many, 200).content()).hasSize(100));

    assertThat(forMany).isEqualTo(forOne).isPositive();
  }

  private long countSql(Runnable work) {
    // 준비 단계의 저장과 이미 읽어 둔 계좌가 횟수에 섞이지 않게 비운다.
    entityManager.flush();
    entityManager.clear();
    Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
    statistics.setStatisticsEnabled(true);
    statistics.clear();
    work.run();
    long count = statistics.getPrepareStatementCount();
    statistics.setStatisticsEnabled(false);
    return count;
  }

  private List<String> allPages(Account account, Sort sort) {
    List<String> ids = new ArrayList<>();
    for (int page = 0; page < 4; page++) {
      transactionHistoryService
          .getHistory(
              account.getAccountId(),
              null,
              null,
              null,
              PageRequest.of(page, 7, sort),
              account.getCustomerId())
          .content()
          .forEach(summary -> ids.add(summary.transactionId()));
    }
    return ids;
  }

  /** 실제 처리처럼 완료까지 마친 거래. 완료하지 않은 채로 저장되는 입금은 없다. */
  private Transaction saveCompleted(TransactionType type, Long from, Long to, BigDecimal amount) {
    Transaction transaction = new Transaction(type, from, to, amount, key(), null);
    transaction.complete(OffsetDateTime.now());
    return transactionRepository.saveAndFlush(transaction);
  }

  private Transaction pendingOtp(Account from, Account to) {
    return transactionRepository
        .findById(Long.valueOf(transfer(from, to, "15000000.00").transactionId()))
        .orElseThrow();
  }

  private void cancel(Transaction transaction) {
    transaction.cancel();
    transactionRepository.saveAndFlush(transaction);
  }

  private static String key() {
    return UUID.randomUUID().toString();
  }

  private void deposit(Account account, String amount) {
    depositService.deposit(
        account.getAccountId(), new BigDecimal(amount), key(), account.getCustomerId());
  }

  private TransferResponse transfer(Account from, Account to, String amount) {
    return transferService.transfer(
        from.getAccountNumber(),
        to.getAccountNumber(),
        new BigDecimal(amount),
        key(),
        null,
        from.getCustomerId());
  }

  private PageResponse<TransactionSummaryResponse> historyOf(Account account) {
    return historyOf(account, 20);
  }

  private PageResponse<TransactionSummaryResponse> historyOf(
      Account account, TransactionHistoryFilter filter) {
    return transactionHistoryService.getHistory(
        account.getAccountId(), filter, null, null, PageRequest.of(0, 20), account.getCustomerId());
  }

  private PageResponse<TransactionSummaryResponse> historyOf(Account account, int size) {
    return transactionHistoryService.getHistory(
        account.getAccountId(), null, null, null, PageRequest.of(0, size), account.getCustomerId());
  }

  private Account saveAccount(BigDecimal balance) {
    return saveAccount(saveCustomer(), balance);
  }

  private Account saveAccount(Long customerId, BigDecimal balance) {
    Account account =
        new Account(
            "110-" + UUID.randomUUID().toString().substring(0, 9),
            customerId,
            AccountType.CHECKING,
            AccountStatus.ACTIVE,
            balance,
            BigDecimal.ZERO,
            OffsetDateTime.now());
    return accountRepository.saveAndFlush(account);
  }

  private Long saveCustomer() {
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
            KycGrade.GENERAL,
            RiskLevel.LOW,
            null,
            null,
            CustomerStatus.ACTIVE);
    return customerRepository.saveAndFlush(customer).getCustomerId();
  }
}
