package com.jbank.auth.repository;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OperatorRepository extends JpaRepository<Operator, Long> {

  Optional<Operator> findByLoginId(String loginId);

  /** 요청마다 부르는 토큰 유효성 확인. 기본키로 한 행만 읽는다. 역할도 여기서 읽어 변경이 다음 요청부터 적용된다. */
  Optional<Operator> findByOperatorIdAndStatusAndTokenVersion(
      Long operatorId, OperatorStatus status, long tokenVersion);

  Optional<Operator> findByRole(OperatorRole role);

  boolean existsByRoleNot(OperatorRole role);

  // 읽고 더해 저장하면 동시 로그아웃에서 증가가 사라질 수 있어 UPDATE 한 문장으로 올린다.
  @Transactional
  @Modifying
  @Query("update Operator o set o.tokenVersion = o.tokenVersion + 1 where o.operatorId = :id")
  int revokeTokens(@Param("id") Long operatorId);

  // 운영자 계정 변경을 한 번에 하나씩 하게 하는 트랜잭션 락. 최초 운영자 생성용과 다른 고정 키다.
  @Query(value = "select 1 from pg_advisory_xact_lock(20160002)", nativeQuery = true)
  int lockForManagement();

  // 비밀번호를 확인한 뒤 바꿀 때까지 관리자의 초기화가 끼어들지 못하게 행을 잠근다.
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from Operator o where o.operatorId = :id")
  Optional<Operator> findByIdForUpdate(@Param("id") Long operatorId);

  // 최초 운영자 생성을 한 번에 한 프로세스만 하게 하는 트랜잭션 락. 숫자는 이 용도로만 쓰는 임의의 고정 키다.
  // 함수가 값을 돌려주지 않아(void) 조회 결과로 받을 수 있게 1을 고른다.
  @Query(value = "select 1 from pg_advisory_xact_lock(20160001)", nativeQuery = true)
  int lockForBootstrap();
}
