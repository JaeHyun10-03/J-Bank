package com.jbank.support.fds.repository;

import com.jbank.support.fds.domain.FdsRuleType;
import com.jbank.support.fds.domain.SuspiciousCaseStatus;
import com.jbank.support.fds.domain.SuspiciousTransaction;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// API-022 조회가 ruleType·기간 필터를 선택적으로 조합해야 해서 AuditLogRepository와
// 같은 방식(JpaSpecificationExecutor)을 쓴다.
public interface SuspiciousTransactionRepository
    extends JpaRepository<SuspiciousTransaction, Long>,
        JpaSpecificationExecutor<SuspiciousTransaction> {

  boolean existsByTransactionIdAndRuleType(Long transactionId, FdsRuleType ruleType);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select s from SuspiciousTransaction s where s.suspiciousTransactionId = :id")
  Optional<SuspiciousTransaction> findByIdForUpdate(@Param("id") Long suspiciousTransactionId);

  long countByCaseStatus(SuspiciousCaseStatus caseStatus);
}
