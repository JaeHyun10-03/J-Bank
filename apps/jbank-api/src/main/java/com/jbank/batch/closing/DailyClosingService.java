package com.jbank.batch.closing;

import com.jbank.batch.closing.DailyClosingRepository.LastClosing;
import com.jbank.common.BankDay;
import com.jbank.ledger.domain.ClosingBlockReason;
import com.jbank.ledger.domain.GlAccount;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 하루를 마감한다(docs/adr/0021). 어긋난 거래가 있으면 마감하지 않고 이유를 남긴다. 금액은 스스로 고치지 않는다 — 자동으로 맞추면 원인이 가려진다.
 *
 * <p>모든 쿼리가 같은 시점을 봐야 하므로 REPEATABLE READ로 돈다. 쿼리 사이에 입금이 끼면 합이 어긋나 보인다. 읽기만 하므로 고객의 거래를 기다리게 하지
 * 않는다.
 */
@Service
public class DailyClosingService {

  private final DailyClosingRepository repository;

  DailyClosingService(DailyClosingRepository repository) {
    this.repository = repository;
  }

  /**
   * 아직 마감하지 않은 가장 이른 날을 마감한다. 날마다 따로 커밋하므로 밀린 날 중 하나가 막혀도 앞의 날은 남고, 막힌 기록도 배치의 실패와 함께 되돌아가지 않는다.
   *
   * @param until 이 날까지 마감한다.
   * @return 마감할 날이 없으면 비어 있다.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
  Optional<ClosingResult> closeNext(LocalDate until) {
    repository.lock();
    LastClosing last =
        repository
            .findLastClosed()
            .orElseThrow(() -> new IllegalStateException("기초잔액이 없어 마감할 수 없습니다"));
    // 기초잔액은 하루의 중간에 만든다. 그날의 나머지도 마감해야 하므로 기초잔액의 날은 같은 날부터 시작한다.
    LocalDate date = last.opening() ? last.date() : last.date().plusDays(1);
    if (date.isAfter(until)) {
      return Optional.empty();
    }
    OffsetDateTime start = last.periodEnd();
    OffsetDateTime end = BankDay.startOf(date.plusDays(1));

    if (repository.closedPeriodsChanged(start)) {
      ClosingResult result =
          new ClosingResult(date, ClosingBlockReason.CLOSED_PERIOD_CHANGED, 0, 0);
      repository.save(result, start, end);
      return Optional.of(result);
    }

    repository.collectEntries(last, end);
    long mismatchCount = repository.findMismatches(last, end);
    Map<GlAccount, AccountTotals> totals = repository.sumByAccount();
    ClosingResult result =
        new ClosingResult(
            date,
            blockedReason(mismatchCount, totals.values()),
            mismatchCount,
            repository.countLateEntries());

    long closingId = repository.save(result, start, end);
    // 막힌 날의 금액도 남긴다. 확정한 값이 아니지만 무엇이 얼마나 다른지 봐야 원인을 찾는다.
    Map<GlAccount, BigDecimal> openingBalances = repository.findBalances(last.closingId());
    // 앞 마감 뒤에 생긴 계정은 앞 마감에 없다. 0원에서 시작한다.
    totals.forEach(
        (account, total) ->
            repository.saveBalance(
                closingId, openingBalances.getOrDefault(account, BigDecimal.ZERO), total));
    if (result.blocked()) {
      repository.saveMismatches(closingId);
    } else {
      repository.saveLateEntries(closingId);
    }
    return Optional.of(result);
  }

  /** 거래별 규칙을 모두 통과해도 전체의 차변과 대변을 다시 맞춰 본다. 규칙이 놓친 경우를 마감 전에 잡는 마지막 확인이다. */
  static ClosingBlockReason blockedReason(long mismatchCount, Collection<AccountTotals> totals) {
    if (mismatchCount > 0) {
      return ClosingBlockReason.MISMATCHED_ENTRIES;
    }
    BigDecimal debit =
        totals.stream().map(AccountTotals::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal credit =
        totals.stream().map(AccountTotals::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
    return debit.compareTo(credit) == 0 ? null : ClosingBlockReason.UNBALANCED;
  }
}
