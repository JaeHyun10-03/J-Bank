package com.jbank.auth.repository;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorStatus;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OperatorRepository extends JpaRepository<Operator, Long> {

  Optional<Operator> findByLoginId(String loginId);

  /** 요청마다 부르는 토큰 유효성 확인. 기본키로 한 행만 본다. */
  boolean existsByOperatorIdAndStatusAndTokenVersion(
      Long operatorId, OperatorStatus status, long tokenVersion);

  // 읽고 더해 저장하면 동시 로그아웃에서 증가가 사라질 수 있어 UPDATE 한 문장으로 올린다.
  @Transactional
  @Modifying
  @Query("update Operator o set o.tokenVersion = o.tokenVersion + 1 where o.operatorId = :id")
  int revokeTokens(@Param("id") Long operatorId);
}
