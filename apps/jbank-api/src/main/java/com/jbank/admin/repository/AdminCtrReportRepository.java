package com.jbank.admin.repository;

import com.jbank.admin.dto.AdminCtrReport;
import com.jbank.support.ctr.domain.CtrReportQueue;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 보고대상에 고객 이름과 계좌번호를 붙여 한 번에 읽는다. */
public interface AdminCtrReportRepository extends Repository<CtrReportQueue, Long> {

  // 마지막 조건만 쓰면 OR라서 인덱스의 시작 위치를 정하지 못한다. 거래일의 범위가 그 위치를 정한다.
  @Query(
      "select new com.jbank.admin.dto.AdminCtrReport("
          + "cast(r.reportId as string), cast(c.customerId as string), c.name, "
          + "cast(a.accountId as string), a.accountNumber, r.transactionDate, "
          + "r.totalCashAmount, r.status, r.createdAt) "
          + "from CtrReportQueue r "
          + "join Account a on a.accountId = r.accountId "
          + "join Customer c on c.customerId = r.customerId "
          + "where r.transactionDate between :from and :to "
          + "and (r.transactionDate < :to or r.reportId < :beforeId) "
          + "order by r.transactionDate desc, r.reportId desc")
  List<AdminCtrReport> findNewest(
      @Param("from") LocalDate from,
      @Param("to") LocalDate to,
      @Param("beforeId") long beforeId,
      Limit limit);
}
