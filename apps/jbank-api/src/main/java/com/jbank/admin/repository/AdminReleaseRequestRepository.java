package com.jbank.admin.repository;

import com.jbank.account.domain.AccountReleaseRequest;
import com.jbank.account.domain.ReleaseRequestStatus;
import com.jbank.admin.dto.AdminReleaseRequest;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 해제 요청에 계좌·소유자·운영자를 붙여 한 번에 읽는다. 모두 번호의 내림차순이다. */
public interface AdminReleaseRequestRepository extends Repository<AccountReleaseRequest, Long> {

  String SELECT =
      "select new com.jbank.admin.dto.AdminReleaseRequest("
          + "cast(r.releaseRequestId as string), r.status, r.reason, "
          + "cast(r.requestedBy as string), requester.loginId, r.requestedAt, "
          + "cast(r.decidedBy as string), decider.loginId, r.decidedAt, r.decisionReason, "
          + "cast(a.accountId as string), a.accountNumber, a.status, "
          + "cast(c.customerId as string), c.name) "
          + "from AccountReleaseRequest r "
          + "join Account a on a.accountId = r.accountId "
          + "join Customer c on c.customerId = a.customerId "
          + "join Operator requester on requester.operatorId = r.requestedBy "
          + "left join Operator decider on decider.operatorId = r.decidedBy ";
  String NEWEST_FIRST = " order by r.releaseRequestId desc";

  @Query(SELECT + "where r.releaseRequestId < :before" + NEWEST_FIRST)
  List<AdminReleaseRequest> findNewest(@Param("before") Long before, Limit limit);

  @Query(SELECT + "where r.status = :status and r.releaseRequestId < :before" + NEWEST_FIRST)
  List<AdminReleaseRequest> findNewestByStatus(
      @Param("status") ReleaseRequestStatus status, @Param("before") Long before, Limit limit);

  @Query(SELECT + "where r.accountId = :accountId" + NEWEST_FIRST)
  List<AdminReleaseRequest> findNewestByAccount(@Param("accountId") Long accountId, Limit limit);

  @Query(SELECT + "where r.releaseRequestId = :id")
  AdminReleaseRequest get(@Param("id") Long releaseRequestId);
}
