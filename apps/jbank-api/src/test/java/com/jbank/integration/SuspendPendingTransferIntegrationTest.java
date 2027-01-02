package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.dto.AccountStatusChangeRequest;
import com.jbank.account.service.AccountService;
import com.jbank.batch.interest.MaturedContractInterestItemProcessor;
import com.jbank.batch.interest.MaturedContractInterestItemWriter;
import com.jbank.customer.domain.KycGrade;
import com.jbank.global.exception.DomainException;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.testsupport.LockWaits;
import com.jbank.testsupport.Race;
import com.jbank.transfer.dto.TransferResponse;
import com.jbank.transfer.service.CreditApplier;
import com.jbank.transfer.service.OtpVerificationService;
import com.jbank.transfer.service.TransferService;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.batch.item.Chunk;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** 1천만 원 초과 이체가 인증번호를 기다리는 사이 보내는 계좌나 받는 계좌가 정지·휴면이 되면 나가지 않고 취소되는지 본다(REQ-09). */
@TestPropertySource(properties = "jbank.transfer.otp.demo-expose=true")
class SuspendPendingTransferIntegrationTest extends AbstractRoleIntegrationTest {

  private static final BigDecimal AMOUNT = new BigDecimal("11000000");
  private static final String COMPLETED = "COMPLETED";

  @Autowired private TransferService transferService;
  @Autowired private OtpVerificationService otpVerificationService;
  @Autowired private AccountService accountService;
  @Autowired private CreditApplier creditApplier;
  @Autowired private MaturedContractInterestItemWriter maturityWriter;
  @Autowired private MaturedContractInterestItemProcessor maturityProcessor;
  @Autowired private ProductContractRepository contractRepository;
  @Autowired private TransactionTemplate transactionTemplate;

  private Long customerId;
  private Account from;
  private Account to;

  @BeforeEach
  void setUp() {
    newAccounts();
  }

  @ParameterizedTest
  @CsvSource({
    "true, SUSPENDED, ACC_009_ACCOUNT_STATUS_INVALID",
    "true, DORMANT, ACC_009_ACCOUNT_STATUS_INVALID",
    "false, SUSPENDED, TXN_004_COUNTERPARTY_ACCOUNT_INVALID",
    "false, DORMANT, TXN_004_COUNTERPARTY_ACCOUNT_INVALID"
  })
  void 맞는_번호여도_거절하고_취소하며_묶인_금액을_푼다(boolean sender, AccountStatus target, String code) {
    TransferResponse pending = request();
    stop(sender ? from : to, target);

    assertThat(verify(pending)).isEqualTo(code);

    assertCancelled(pending);
    // 다시 눌러도 결과가 같다. 정지를 풀어도 되살아나지 않는다.
    assertThat(verify(pending)).isEqualTo("TXN_005_TRANSACTION_NOT_PENDING");
  }

  @Test
  void 두_계좌가_모두_정지되면_보내는_계좌의_사유로_거절한다() {
    TransferResponse pending = request();
    stop(from, AccountStatus.SUSPENDED);
    stop(to, AccountStatus.SUSPENDED);

    assertThat(verify(pending)).isEqualTo("ACC_009_ACCOUNT_STATUS_INVALID");
    assertCancelled(pending);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void 정지가_먼저_잠그면_기다리던_인증은_거절된다(boolean sender) throws Exception {
    TransferResponse pending = request();

    var outcome =
        LockWaits.run(
            transactionTemplate,
            jdbcTemplate,
            () -> stop(sender ? from : to, AccountStatus.SUSPENDED),
            () -> verify(pending));

    assertThat(outcome.second())
        .isEqualTo(
            sender ? "ACC_009_ACCOUNT_STATUS_INVALID" : "TXN_004_COUNTERPARTY_ACCOUNT_INVALID");
    assertCancelled(pending);
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void 인증이_먼저_잠그면_이체가_한_건_끝난_뒤_정지된다(boolean sender) throws Exception {
    TransferResponse pending = request();

    LockWaits.run(
        transactionTemplate,
        jdbcTemplate,
        () -> transferService.completeAfterOtp(Long.valueOf(pending.transactionId())),
        () -> stop(sender ? from : to, AccountStatus.SUSPENDED));

    assertThat(transferStatus(pending)).isEqualTo(COMPLETED);
    assertThat(ledgerCount(pending)).isEqualTo(1);
    assertThat(accountStatus(sender ? from : to)).isEqualTo("SUSPENDED");
  }

  @Test
  void 같은_순간에_여러_번_겹쳐도_완료이거나_취소이거나_둘_중_하나다() throws Exception {
    for (int round = 0; round < 20; round++) {
      newAccounts();
      TransferResponse pending = request();
      Account stopped = round % 2 == 0 ? from : to;

      List<String> results =
          Race.run(
              List.<Callable<String>>of(
                  () -> verify(pending), () -> stop(stopped, AccountStatus.SUSPENDED)));

      if (COMPLETED.equals(results.getFirst())) {
        assertThat(ledgerCount(pending)).isEqualTo(1);
        assertThat(transferStatus(pending)).isEqualTo(COMPLETED);
        assertThat(holdAmount()).isEqualByComparingTo("0");
      } else {
        assertCancelled(pending);
      }
    }
  }

  @Test
  void 정지하기_전에_접수된_입금과_만기_지급은_그대로_들어온다() {
    transferService.transfer(
        from.getAccountNumber(),
        to.getAccountNumber(),
        new BigDecimal("1000"),
        UUID.randomUUID().toString(),
        null,
        customerId);
    Long contractId = saveContract(to);
    stop(to, AccountStatus.SUSPENDED);

    creditApplier.applyForAccount(to.getAccountId());
    transactionTemplate.executeWithoutResult(
        status ->
            maturityWriter.write(
                Chunk.of(
                    maturityProcessor.process(
                        contractRepository.findById(contractId).orElseThrow()))));

    assertThat(
            jdbcTemplate.queryForObject(
                "select current_balance_cache from accounts where account_id = ?",
                BigDecimal.class,
                to.getAccountId()))
        .isEqualByComparingTo("11260");
  }

  private void newAccounts() {
    customerId = saveCustomer(KycGrade.GENERAL).getCustomerId();
    from = saveAccount(customerId, "30000000.00");
    to = saveAccount(customerId, "0.00");
  }

  private TransferResponse request() {
    TransferResponse pending =
        transferService.transfer(
            from.getAccountNumber(),
            to.getAccountNumber(),
            AMOUNT,
            UUID.randomUUID().toString(),
            null,
            customerId);
    assertThat(pending.demoOtpCode()).isNotBlank();
    assertThat(holdAmount()).isEqualByComparingTo(AMOUNT);
    return pending;
  }

  private String verify(TransferResponse pending) {
    return codeOf(
        () ->
            otpVerificationService
                .verify(Long.valueOf(pending.transactionId()), pending.demoOtpCode(), customerId)
                .status()
                .name());
  }

  private String stop(Account account, AccountStatus target) {
    return accountService
        .changeStatus(account.getAccountId(), new AccountStatusChangeRequest(target, "이상거래 의심"), 1L)
        .status()
        .name();
  }

  private static String codeOf(Supplier<String> action) {
    try {
      return action.get();
    } catch (DomainException e) {
      return e.getErrorCode().name();
    }
  }

  private void assertCancelled(TransferResponse pending) {
    assertThat(transferStatus(pending)).isEqualTo("CANCELLED");
    assertThat(ledgerCount(pending)).isZero();
    assertThat(holdAmount()).isEqualByComparingTo("0");
  }

  private String transferStatus(TransferResponse pending) {
    return jdbcTemplate.queryForObject(
        "select status from transactions where transaction_id = ?",
        String.class,
        Long.valueOf(pending.transactionId()));
  }

  private int ledgerCount(TransferResponse pending) {
    return jdbcTemplate.queryForObject(
        "select count(*) from ledger_entries where transaction_id = ?",
        Integer.class,
        Long.valueOf(pending.transactionId()));
  }

  private BigDecimal holdAmount() {
    return jdbcTemplate.queryForObject(
        "select hold_amount from accounts where account_id = ?",
        BigDecimal.class,
        from.getAccountId());
  }

  private String accountStatus(Account account) {
    return jdbcTemplate.queryForObject(
        "select status from accounts where account_id = ?", String.class, account.getAccountId());
  }

  private Long saveContract(Account account) {
    String code = "STOP-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update(
        "insert into products (product_code, product_name, interest_rate, min_subscription_amount, contract_period_months)"
            + " values (?, '정지 계좌 만기 검증용', 0.0300, 1000, 12)",
        code);
    Long contractId =
        jdbcTemplate.queryForObject(
            "insert into product_contracts (customer_id, product_code, account_id, subscription_amount,"
                + " subscribed_at, maturity_at, status) values (?, ?, ?, 10000, now() - interval '1 year',"
                + " now(), 'ACTIVE') returning contract_id",
            Long.class,
            customerId,
            code,
            account.getAccountId());
    // 가입 출금 거래가 없는 계약은 지급을 보류한다.
    jdbcTemplate.update(
        "insert into transactions (transaction_type, from_account_id, amount, idempotency_key, status)"
            + " values ('SUBSCRIPTION', ?, 10000, ?, 'COMPLETED')",
        account.getAccountId(),
        "SUBSCRIBE-" + contractId);
    return contractId;
  }
}
