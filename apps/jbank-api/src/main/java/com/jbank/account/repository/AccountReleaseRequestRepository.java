package com.jbank.account.repository;

import com.jbank.account.domain.AccountReleaseRequest;
import com.jbank.account.domain.ReleaseRequestStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 잠그는 메서드는 계좌를 FOR UPDATE로 잠근 뒤에만 부른다(계좌 → 해제 요청). */
public interface AccountReleaseRequestRepository
    extends JpaRepository<AccountReleaseRequest, Long> {

  // 잠글 계좌를 알아내려고 번호만 읽는다. 엔티티로 읽어 두면 잠근 뒤에도 영속성 컨텍스트가 옛 상태를 돌려준다.
  @Query("select r.accountId from AccountReleaseRequest r where r.releaseRequestId = :id")
  Optional<Long> findAccountId(@Param("id") Long releaseRequestId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from AccountReleaseRequest r where r.releaseRequestId = :id")
  Optional<AccountReleaseRequest> findByIdForUpdate(@Param("id") Long releaseRequestId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<AccountReleaseRequest> findByAccountIdAndStatus(
      Long accountId, ReleaseRequestStatus status);

  long countByStatus(ReleaseRequestStatus status);

  boolean existsByAccountIdAndStatus(Long accountId, ReleaseRequestStatus status);
}
