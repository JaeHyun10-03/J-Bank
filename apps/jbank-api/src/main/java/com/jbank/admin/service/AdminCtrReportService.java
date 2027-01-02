package com.jbank.admin.service;

import com.jbank.admin.dto.AdminCtrReport;
import com.jbank.admin.repository.AdminCtrReportRepository;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 고액현금거래 보고대상 조회(API-021). */
@Service
public class AdminCtrReportService {

  // 생략한 기간을 대신하는 값. DB가 다룰 수 있는 범위 안에서 모든 거래일을 덮는다.
  private static final LocalDate EARLIEST = LocalDate.of(1900, 1, 1);
  private static final LocalDate LATEST = LocalDate.of(9999, 12, 31);

  private final AdminCtrReportRepository ctrReportRepository;
  private final PersonalDataAccess personalDataAccess;

  public AdminCtrReportService(
      AdminCtrReportRepository ctrReportRepository, PersonalDataAccess personalDataAccess) {
    this.ctrReportRepository = ctrReportRepository;
    this.personalDataAccess = personalDataAccess;
  }

  // 조회와 열람 기록을 한 트랜잭션으로 묶는다. 기록하지 못하면 자료도 나가지 않는다.
  @Transactional
  public CursorPage<AdminCtrReport> search(
      LocalDate from, LocalDate to, String encodedCursor, int size, OperatorViewer viewer) {
    LocalDate start = from == null ? EARLIEST : from;
    LocalDate end = to == null ? LATEST : to;
    // DB가 담지 못하는 날짜를 그대로 넘기면 500이 된다.
    if (start.isBefore(EARLIEST) || end.isAfter(LATEST)) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "조회할 수 없는 날짜입니다. 기간을 확인해주세요");
    }
    if (start.isAfter(end)) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "조회 시작이 끝보다 늦습니다. 기간을 확인해주세요");
    }
    long beforeId = Long.MAX_VALUE;
    Cursor cursor = Cursor.parseTimed(encodedCursor);
    if (cursor != null && cursor.at().toLocalDate().isBefore(EARLIEST)) {
      throw new DomainException(
          ErrorCode.COMMON_001_VALIDATION_FAILED, "다음 위치(cursor) 값이 올바르지 않습니다");
    }
    if (cursor != null && !cursor.at().toLocalDate().isAfter(end)) {
      end = cursor.at().toLocalDate();
      beforeId = cursor.id();
    }
    List<AdminCtrReport> rows =
        ctrReportRepository.findNewest(start, end, beforeId, Limit.of(size + 1));
    return personalDataAccess.list(
        viewer,
        "CTR_REPORTS",
        CursorPage.of(rows, size, AdminCtrReportService::cursorOf, Function.identity()),
        DemoView::ctrReport);
  }

  // 커서는 시각을 담는다. 거래일을 그날의 00:00(UTC)으로 바꿔 담고, 읽을 때 날짜만 꺼낸다.
  private static Cursor cursorOf(AdminCtrReport row) {
    return new Cursor(
        row.transactionDate().atStartOfDay().atOffset(ZoneOffset.UTC),
        Long.parseLong(row.reportId()));
  }
}
