package com.jbank.batch.reconciliation;

import com.jbank.account.domain.Account;
import com.jbank.account.repository.AccountRepository;
import com.jbank.batch.closing.DailyClosingRepository;
import com.jbank.ledger.domain.EntryType;
import com.jbank.ledger.repository.AccountLedgerBalance;
import com.jbank.ledger.repository.LedgerEntryRepository;
import com.jbank.support.reconciliation.domain.AccountMismatch;
import com.jbank.support.reconciliation.domain.GeneralLedgerCheck;
import com.jbank.support.reconciliation.domain.ReconciliationRun;
import com.jbank.support.reconciliation.repository.ReconciliationRunRepository;
import com.jbank.transfer.repository.PendingCreditRepository;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.StepContribution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.repeat.RepeatStatus;

/**
 * 전 계좌의 원장 합산 값과 캐시 잔액을 비교하고, 이체의 차변/대변 합이 일치하는지 검증한다(구현계획 W5). 이체 입금은 수신 계좌에 비동기로 반영되므로(ADR 0012)
 * 차변은 이미 기록됐는데 대변은 아직인 금액(미반영 입금 대기)을 더해 비교하고, 1분 넘게 반영되지 않은 입금은 경고한다. 은행 쪽 기록까지 넣은 모든 계정의 차변/대변,
 * 정기예금과 계약의 합, 마지막 마감과 원장의 합도 비교한다(ADR 0021). 쿼리 사이에 반영이 끼어 오탐이 나지 않게 스텝은 REPEATABLE READ 한 트랜잭션에서
 * 돈다(LedgerReconciliationJobConfig). 불일치는 자동 보정하지 않고 결과와 로그로만 남긴다 — 금융 시스템에서 정합성 불일치를 자동 보정하는 것은
 * 원인을 은폐하는 행위이기 때문이다.
 */
public class LedgerReconciliationTasklet implements Tasklet {

  private static final Logger log = LoggerFactory.getLogger(LedgerReconciliationTasklet.class);

  static final long STALE_PENDING_SECONDS = 60;

  private final AccountRepository accountRepository;
  private final LedgerEntryRepository ledgerEntryRepository;
  private final PendingCreditRepository pendingCreditRepository;
  private final GeneralLedgerCheckRepository generalLedgerCheckRepository;
  private final ReconciliationRunRepository reconciliationRunRepository;

  public LedgerReconciliationTasklet(
      AccountRepository accountRepository,
      LedgerEntryRepository ledgerEntryRepository,
      PendingCreditRepository pendingCreditRepository,
      GeneralLedgerCheckRepository generalLedgerCheckRepository,
      ReconciliationRunRepository reconciliationRunRepository) {
    this.accountRepository = accountRepository;
    this.ledgerEntryRepository = ledgerEntryRepository;
    this.pendingCreditRepository = pendingCreditRepository;
    this.generalLedgerCheckRepository = generalLedgerCheckRepository;
    this.reconciliationRunRepository = reconciliationRunRepository;
  }

  @Override
  public RepeatStatus execute(StepContribution contribution, ChunkContext chunkContext) {
    List<Account> accounts = accountRepository.findAll();
    List<AccountMismatch> mismatches = findAccountMismatches(accounts);
    // 결과는 검사와 같은 트랜잭션에서 저장한다. 저장하지 못하면 잡도 실패해야 검사한 것으로 보이지 않는다.
    ReconciliationRun run =
        reconciliationRunRepository.save(
            new ReconciliationRun(
                accounts.size(),
                mismatches,
                ledgerEntryRepository.sumTransferAmountByEntryType(EntryType.DEBIT),
                ledgerEntryRepository.sumTransferAmountByEntryType(EntryType.CREDIT),
                pendingCreditRepository.sumUnapplied(),
                pendingCreditRepository.countUnappliedOlderThan(STALE_PENDING_SECONDS),
                generalLedgerCheckRepository.check(DailyClosingRepository.LATE_LOOKBACK_DAYS)));

    if (!run.isTransferBalanced()) {
      log.warn(
          "이체 차변/대변 합 불일치: 차변합={}, 대변합={}, 미반영입금={}",
          run.getTransferDebitTotal(),
          run.getTransferCreditTotal(),
          run.getUnappliedCreditTotal());
    }
    if (run.getStaleCreditCount() > 0) {
      log.warn("1분 넘게 반영되지 않은 입금 대기: {}건", run.getStaleCreditCount());
    }
    warnGeneralLedger(run.getGeneralLedger());
    log.info(
        "원장 정합성 대사 완료: 계좌 불일치 {}건, 이체 차변/대변 불일치 {}",
        run.getMismatchedAccounts(),
        run.isTransferBalanced() ? "없음" : "있음");
    return RepeatStatus.FINISHED;
  }

  private static void warnGeneralLedger(GeneralLedgerCheck check) {
    if (!check.balanced()) {
      log.warn("전체 차변/대변 합 불일치: 차변합={}, 대변합={}", check.debitTotal(), check.creditTotal());
    }
    if (!check.timeDepositMatched()) {
      log.warn(
          "정기예금 불일치: 계정잔액={}, 가입중계약합={}", check.timeDepositBalance(), check.activeContractTotal());
    }
    if (!check.closedDepositMatched()) {
      log.warn(
          "마감한 보통예금 불일치: 마감잔액={}, 원장합={}", check.closedDepositBalance(), check.closedLedgerTotal());
    }
  }

  private List<AccountMismatch> findAccountMismatches(List<Account> accounts) {
    Map<Long, BigDecimal> ledgerBalances =
        ledgerEntryRepository.sumBalanceByAccount().stream()
            .collect(
                Collectors.toMap(
                    AccountLedgerBalance::accountId, AccountLedgerBalance::ledgerBalance));

    List<AccountMismatch> mismatches = new ArrayList<>();
    for (Account account : accounts) {
      BigDecimal ledgerBalance =
          ledgerBalances.getOrDefault(account.getAccountId(), BigDecimal.ZERO);
      if (ledgerBalance.compareTo(account.getCurrentBalanceCache()) != 0) {
        mismatches.add(
            new AccountMismatch(
                account.getAccountId(), account.getCurrentBalanceCache(), ledgerBalance));
        log.warn(
            "계좌 잔액 불일치: accountId={}, 캐시잔액={}, 원장합산={}",
            account.getAccountId(),
            account.getCurrentBalanceCache(),
            ledgerBalance);
      }
    }
    return mismatches;
  }
}
