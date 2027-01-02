package com.jbank.admin.service;

import com.jbank.admin.dto.AdminAccountingEntry;
import com.jbank.admin.dto.AdminDailyClosing;
import com.jbank.admin.dto.AdminDailyClosingDetail;
import com.jbank.admin.dto.DailyClosingState;
import com.jbank.admin.repository.AdminAccountingRepository;
import com.jbank.admin.repository.AdminAccountingRepository.Progress;
import com.jbank.common.BankDay;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.ledger.domain.GlAccount;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 일마감의 조회. 장부를 바꾸는 기능은 두지 않는다. 고객을 알 수 있는 값이 없어 열람을 기록하지 않는다. */
@Service
public class AdminAccountingService {

  private final AdminAccountingRepository accountingRepository;
  private final Clock clock;

  public AdminAccountingService(AdminAccountingRepository accountingRepository, Clock clock) {
    this.accountingRepository = accountingRepository;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public CursorPage<AdminDailyClosing> getClosings(String cursor, int size) {
    Cursor before = Cursor.parseId(cursor);
    return CursorPage.of(
        accountingRepository.findClosings(before == null ? Long.MAX_VALUE : before.id(), size + 1),
        size,
        closing -> Cursor.of(Long.parseLong(closing.closingId())),
        Function.identity());
  }

  @Transactional(readOnly = true)
  public AdminDailyClosingDetail getClosing(long closingId) {
    AdminDailyClosing closing = find(closingId);
    return new AdminDailyClosingDetail(
        closing,
        accountingRepository.findBalances(closingId),
        accountingRepository.findMismatches(closingId),
        accountingRepository.findLateEntries(closingId));
  }

  /** 막힌 날은 들어갈 거래가 정해지지 않았고 기초잔액은 거래마다의 기록이 없어 비어 있다. */
  @Transactional(readOnly = true)
  public CursorPage<AdminAccountingEntry> getEntries(
      long closingId, GlAccount account, String cursor, int size) {
    Cursor before = Cursor.parseTimed(cursor);
    AdminDailyClosing closing = find(closingId);
    if (closing.type() == AdminDailyClosing.Type.OPENING
        || closing.status() == AdminDailyClosing.Status.BLOCKED) {
      return new CursorPage<>(List.of(), null);
    }
    return CursorPage.of(
        accountingRepository.findEntries(closing, account, before, size + 1),
        size,
        entry -> new Cursor(entry.occurredAt(), Long.parseLong(entry.entryId())),
        Function.identity());
  }

  DailyClosingState state() {
    Progress progress = accountingRepository.findProgress();
    if (progress.blocked()) {
      return DailyClosingState.BLOCKED;
    }
    LocalDate yesterday = BankDay.of(clock.instant()).minusDays(1);
    return progress.lastClosedDate() == null || progress.lastClosedDate().isBefore(yesterday)
        ? DailyClosingState.BEHIND
        : DailyClosingState.OK;
  }

  private AdminDailyClosing find(long closingId) {
    return accountingRepository
        .findClosing(closingId)
        .orElseThrow(() -> new DomainException(ErrorCode.COMMON_004_NOT_FOUND));
  }
}
