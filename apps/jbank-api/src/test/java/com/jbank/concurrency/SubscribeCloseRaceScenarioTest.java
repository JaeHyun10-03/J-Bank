package com.jbank.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountNumberGenerator;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.service.AccountService;
import com.jbank.account.service.PendingReleaseCloser;
import com.jbank.global.config.ClockConfig;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.product.domain.Product;
import com.jbank.product.domain.ProductStatus;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import com.jbank.product.service.ProductService;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 상품 가입이 해지·출금과 겹쳐도 "해지된 계좌 + 가입 중인 계약"이나 잔액·원장 불일치가 남지 않아야 한다(REQ-09). 가입이 계좌를 락 없이 먼저 읽으면, 그 사이
 * 커밋된 출금과 해지를 모른 채 옛 상태·잔액으로 진행한다.
 */
@Import({
  ProductService.class,
  AccountService.class,
  PendingReleaseCloser.class,
  ClockConfig.class,
  AccountNumberGenerator.class
})
class SubscribeCloseRaceScenarioTest extends AbstractConcurrencyTest {

  private static final BigDecimal AMOUNT = new BigDecimal("100000");
  private static final String OK = "OK";

  @Autowired private ProductService productService;
  @Autowired private AccountService accountService;
  @Autowired private ProductRepository productRepository;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private EntityManager entityManager;
  @MockitoSpyBean private ProductContractRepository productContractRepository;

  private final ExecutorService executor = Executors.newFixedThreadPool(2);
  private String productCode;

  @BeforeEach
  void saveProduct() {
    productCode = "RACE-" + UUID.randomUUID().toString().substring(0, 8);
    productRepository.saveAndFlush(
        new Product(
            productCode,
            "경합 검증용",
            new BigDecimal("0.0300"),
            new BigDecimal("1000"),
            12,
            ProductStatus.ON_SALE));
  }

  @AfterEach
  void stop() {
    executor.shutdownNow();
  }

  @Test
  void 가입이_계좌를_읽은_뒤에_온_출금과_해지는_가입이_끝날_때까지_기다린다() throws Exception {
    Account account = saveFundedAccount(AMOUNT);
    CountDownLatch accountRead = new CountDownLatch(1);
    CountDownLatch resume = new CountDownLatch(1);
    // 계약 저장은 계좌를 읽고 검사한 바로 다음 단계다. 여기서 멈춰 다른 요청이 끼어들 틈을 만든다.
    Mockito.doAnswer(
            invocation -> {
              accountRead.countDown();
              assertThat(resume.await(20, TimeUnit.SECONDS)).isTrue();
              // 리포지토리는 인터페이스 프록시라 원래 메서드를 부를 수 없어, 새 엔티티의 save와 같은 persist를 쓴다.
              entityManager.persist(invocation.getArgument(0));
              return invocation.getArgument(0);
            })
        .when(productContractRepository)
        .save(ArgumentMatchers.any());

    Future<String> subscribing = executor.submit(subscribe(account));
    assertThat(accountRead.await(10, TimeUnit.SECONDS)).isTrue();
    Future<String> emptyingAndClosing =
        executor.submit(() -> withdrawAll(account).call() + "," + close(account).call());
    boolean waited = false;
    try {
      emptyingAndClosing.get(1, TimeUnit.SECONDS);
    } catch (TimeoutException e) {
      waited = true;
    }
    resume.countDown();
    String subscribed = subscribing.get(20, TimeUnit.SECONDS);
    String others = emptyingAndClosing.get(20, TimeUnit.SECONDS);

    // 락이 없으면 출금·해지가 먼저 끝나 버린다. 결과까지 함께 남겨 실패 원인을 바로 알 수 있게 한다.
    assertConsistent(account, "가입=" + subscribed + ", 출금·해지=" + others);
    assertThat(waited).isTrue();
    assertThat(subscribed).isEqualTo(OK);
    assertThat(others)
        .isEqualTo(
            ErrorCode.TXN_001_INSUFFICIENT_BALANCE
                + ","
                + ErrorCode.ACC_013_ACTIVE_CONTRACT_EXISTS);
  }

  @Test
  void 출금_해지와_가입을_동시에_20번_실행해도_해지된_계좌에_계약이_남지_않는다() throws Exception {
    for (int i = 0; i < 20; i++) {
      Account account = saveFundedAccount(AMOUNT);
      List<String> results =
          runTogether(
              subscribe(account), () -> withdrawAll(account).call() + "," + close(account).call());

      assertConsistent(account, i + "번째: " + results);
      // 돈은 한 번만 나갈 수 있으므로 가입과 출금 중 정확히 하나만 성공한다.
      assertThat(results.get(0).equals(OK) ^ results.get(1).startsWith(OK))
          .as("%d번째: %s", i, results)
          .isTrue();
    }
  }

  @Test
  void 같은_계좌로_동시에_두_번_가입해도_교착_없이_둘_다_정확히_출금된다() throws Exception {
    for (int i = 0; i < 20; i++) {
      Account account = saveFundedAccount(AMOUNT.multiply(new BigDecimal("2")));

      List<String> results = runTogether(subscribe(account), subscribe(account));

      assertThat(results).as("%d번째", i).containsExactly(OK, OK);
      assertThat(activeContracts(account)).isEqualTo(2);
      assertConsistent(account, i + "번째: " + results);
      assertThat(
              accountRepository
                  .findById(account.getAccountId())
                  .orElseThrow()
                  .getCurrentBalanceCache())
          .isEqualByComparingTo("0");
    }
  }

  @Test
  void 한_건만_가입할_잔액이면_동시에_두_번_가입해도_한_건만_성공한다() throws Exception {
    Account account = saveFundedAccount(AMOUNT);

    List<String> results = runTogether(subscribe(account), subscribe(account));

    assertThat(results)
        .containsExactlyInAnyOrder(OK, ErrorCode.TXN_001_INSUFFICIENT_BALANCE.name());
    assertThat(activeContracts(account)).isEqualTo(1);
    assertConsistent(account, results.toString());
  }

  private List<String> runTogether(Callable<String> first, Callable<String> second)
      throws Exception {
    CyclicBarrier barrier = new CyclicBarrier(2);
    Future<String> a = executor.submit(afterBarrier(barrier, first));
    Future<String> b = executor.submit(afterBarrier(barrier, second));
    return List.of(a.get(30, TimeUnit.SECONDS), b.get(30, TimeUnit.SECONDS));
  }

  private static Callable<String> afterBarrier(CyclicBarrier barrier, Callable<String> action) {
    return () -> {
      barrier.await(10, TimeUnit.SECONDS);
      return action.call();
    };
  }

  private Callable<String> subscribe(Account account) {
    return resultOf(
        () ->
            productService.subscribe(
                productCode,
                new ProductSubscribeRequest(account.getAccountNumber(), AMOUNT),
                UUID.randomUUID().toString(),
                account.getCustomerId()));
  }

  private Callable<String> withdrawAll(Account account) {
    return resultOf(
        () ->
            withdrawalService.withdraw(
                account.getAccountId(),
                AMOUNT,
                UUID.randomUUID().toString(),
                account.getCustomerId()));
  }

  private Callable<String> close(Account account) {
    return resultOf(() -> accountService.close(account.getAccountId(), account.getCustomerId()));
  }

  /** 업무 규칙에 따른 거절만 결과로 바꾼다. 교착 같은 예상 밖 예외는 그대로 던져 테스트를 실패시킨다. */
  private static Callable<String> resultOf(Runnable action) {
    return () -> {
      try {
        action.run();
        return OK;
      } catch (DomainException e) {
        return e.getErrorCode().name();
      }
    };
  }

  private Account saveFundedAccount(BigDecimal amount) {
    Account account = saveAccount(BigDecimal.ZERO);
    depositService.deposit(
        account.getAccountId(), amount, UUID.randomUUID().toString(), account.getCustomerId());
    return account;
  }

  private long activeContracts(Account account) {
    return jdbcTemplate.queryForObject(
        "select count(*) from product_contracts where account_id = ? and status = 'ACTIVE'",
        Long.class,
        account.getAccountId());
  }

  private void assertConsistent(Account account, String context) {
    Account updated = accountRepository.findById(account.getAccountId()).orElseThrow();
    assertThat(updated.getStatus() == AccountStatus.CLOSED && activeContracts(account) > 0)
        .as("해지된 계좌에 가입 중인 계약이 남음 (%s)", context)
        .isFalse();
    BigDecimal ledgerSum =
        jdbcTemplate.queryForObject(
            "select coalesce(sum(case entry_type when 'CREDIT' then amount else -amount end), 0)"
                + " from ledger_entries where account_id = ?",
            BigDecimal.class,
            account.getAccountId());
    assertThat(updated.getCurrentBalanceCache())
        .as("잔액과 원장 합 (%s)", context)
        .isEqualByComparingTo(ledgerSum);
  }
}
