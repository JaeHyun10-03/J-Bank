package com.jbank.concurrency;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.common.otp.OneTimeCodeStore.Result;
import com.jbank.global.exception.ErrorCode;
import com.jbank.transfer.domain.TransactionException;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.dto.TransferResponse;
import com.jbank.transfer.service.OtpService;
import com.jbank.transfer.service.OtpVerificationService;
import com.jbank.transfer.service.PendingOtpCancellationService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/** 인증번호를 동시에 여러 번 넣어도 한도(5회)를 넘겨 비교할 수 없고, 정답이 섞여도 돈은 한 번만 빠진다. */
@Import({OtpVerificationService.class, PendingOtpCancellationService.class})
class TransferOtpRaceScenarioTest extends AbstractConcurrencyTest {

  private static final int THREADS = 20;
  private static final BigDecimal AMOUNT = new BigDecimal("15000000.00");

  @Autowired private OtpService otpService;
  @Autowired private OtpVerificationService otpVerificationService;

  @Test
  void 틀린_번호_20건을_동시에_넣어도_비교는_5회를_넘지_않는다() throws Exception {
    for (int round = 0; round < 10; round++) {
      Long transactionId = openPendingTransfer();
      String wrong = wrongCode(otpService.issue(transactionId));

      List<Result> results = race(THREADS, i -> () -> otpService.verify(transactionId, wrong));

      // 비교했다는 결과(불일치·한도 도달)만 센다. 나머지는 번호가 폐기돼 비교 없이 만료로 끝나야 한다.
      assertThat(results).filteredOn(r -> r == Result.MISMATCH).hasSize(4);
      assertThat(results).filteredOn(r -> r == Result.LIMIT_EXCEEDED).hasSize(1);
      assertThat(results).filteredOn(r -> r == Result.EXPIRED).hasSize(THREADS - 5);
    }
  }

  @Test
  void 한도에_도달한_뒤에는_정답을_넣어도_통과하지_못한다() throws Exception {
    Long transactionId = openPendingTransfer();
    String code = otpService.issue(transactionId);
    race(5, i -> () -> otpService.verify(transactionId, wrongCode(code)));

    assertThat(otpService.verify(transactionId, code)).isEqualTo(Result.EXPIRED);
  }

  @Test
  void 정답을_동시에_여러_번_넣어도_이체는_한_번만_완료된다() throws Exception {
    Account from = saveAccount(new BigDecimal("50000000.00"));
    Account to = saveAccount(BigDecimal.ZERO);
    Long transactionId = openPendingTransfer(from, to);
    String code = otpService.issue(transactionId);

    List<Boolean> completed =
        race(
            THREADS,
            i ->
                () -> {
                  try {
                    String input = i % 4 == 0 ? code : wrongCode(code);
                    return otpVerificationService
                            .verify(transactionId, input, from.getCustomerId())
                            .status()
                        == TransactionStatus.COMPLETED;
                  } catch (RuntimeException e) {
                    return false;
                  }
                });

    long successes = completed.stream().filter(Boolean::booleanValue).count();
    assertThat(successes).isLessThanOrEqualTo(1);
    Account after = accountRepository.findById(from.getAccountId()).orElseThrow();
    BigDecimal expected =
        successes == 1 ? new BigDecimal("35000000.00") : new BigDecimal("50000000.00");
    assertThat(after.getCurrentBalanceCache()).isEqualByComparingTo(expected);
    assertThat(after.getHoldAmount()).isEqualByComparingTo("0");
    assertThat(ledgerEntryRepository.findByAccountId(from.getAccountId())).hasSize((int) successes);
  }

  @Test
  void 정답만_동시에_넣으면_반드시_한_번_완료된다() throws Exception {
    // 뒤 요청이 이미 쓴 번호를 만료로 보고 취소하면 완료가 0건이 된다. 순서에 따라 드러나므로 여러 번 겨룬다.
    for (int round = 0; round < 20; round++) {
      Account from = saveAccount(new BigDecimal("50000000.00"));
      Long transactionId = openPendingTransfer(from, saveAccount(BigDecimal.ZERO));
      String code = otpService.issue(transactionId);

      List<String> outcomes =
          race(
              THREADS,
              i ->
                  () -> {
                    try {
                      return otpVerificationService
                          .verify(transactionId, code, from.getCustomerId())
                          .status()
                          .name();
                    } catch (TransactionException e) {
                      return e.getErrorCode().name();
                    }
                  });

      assertThat(outcomes).filteredOn("COMPLETED"::equals).hasSize(1);
      assertThat(outcomes)
          .filteredOn(ErrorCode.TXN_005_TRANSACTION_NOT_PENDING.name()::equals)
          .hasSize(THREADS - 1);
      Account after = accountRepository.findById(from.getAccountId()).orElseThrow();
      assertThat(after.getCurrentBalanceCache()).isEqualByComparingTo("35000000.00");
      assertThat(after.getHoldAmount()).isEqualByComparingTo("0");
    }
  }

  private Long openPendingTransfer() {
    return openPendingTransfer(
        saveAccount(new BigDecimal("50000000.00")), saveAccount(BigDecimal.ZERO));
  }

  private Long openPendingTransfer(Account from, Account to) {
    TransferResponse response =
        transferService.transfer(
            from.getAccountNumber(),
            to.getAccountNumber(),
            AMOUNT,
            UUID.randomUUID().toString(),
            null,
            from.getCustomerId());
    assertThat(response.status()).isEqualTo(TransactionStatus.PENDING_OTP);
    return Long.valueOf(response.transactionId());
  }

  private static String wrongCode(String code) {
    return code.equals("000000") ? "111111" : "000000";
  }

  private interface TaskFactory<T> {
    Callable<T> create(int index);
  }

  private static <T> List<T> race(int threads, TaskFactory<T> factory) throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    CyclicBarrier start = new CyclicBarrier(threads);
    try {
      List<Future<T>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        Callable<T> task = factory.create(i);
        futures.add(
            executor.submit(
                () -> {
                  start.await(10, TimeUnit.SECONDS);
                  return task.call();
                }));
      }
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      executor.shutdownNow();
    }
  }
}
