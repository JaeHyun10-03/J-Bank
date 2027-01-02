package com.jbank.scheduled.repository;

import com.jbank.scheduled.domain.ScheduledTransfer;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 예약이체 저장소. 여러 행을 잠글 때 순서는 고객 → 예약이체 → 계좌다. 잠그는 조회는 그 트랜잭션에서 예약을 처음 읽는 쿼리여야 한다 — 먼저 읽어 두면 영속성 컨텍스트가
 * 옛 값을 돌려준다.
 */
public interface ScheduledTransferRepository extends JpaRepository<ScheduledTransfer, Long> {

  Optional<ScheduledTransfer> findByCustomerIdAndIdempotencyKey(
      Long customerId, String idempotencyKey);

  Optional<ScheduledTransfer> findByScheduledTransferIdAndCustomerId(
      Long scheduledTransferId, Long customerId);

  // 같은 고객의 등록과 인증 확인을 한 줄로 세워 건수 한도를 지킨다. FOR NO KEY UPDATE는 외래키 확인(KEY SHARE)과
  // 충돌하지 않아, 계좌를 잠근 뒤 이 고객을 참조하는 행을 저장하는 다른 트랜잭션과 교착이 없다.
  @Query(
      value = "select customer_id from customers where customer_id = :customerId for no key update",
      nativeQuery = true)
  Optional<Long> lockCustomer(@Param("customerId") Long customerId);

  @Query(
      value =
          "select * from scheduled_transfers where scheduled_transfer_id = :id "
              + "and customer_id = :customerId for no key update",
      nativeQuery = true)
  Optional<ScheduledTransfer> lockOwned(@Param("id") Long id, @Param("customerId") Long customerId);

  // 유효시간이 지난 인증 대기는 정리되기 전이라도 진행 중으로 세지 않는다.
  @Query(
      "select count(s) from ScheduledTransfer s where s.customerId = :customerId and "
          + "(s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.ACTIVE or "
          + "(s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.PENDING_OTP "
          + "and s.otpExpiresAt > :now))")
  long countInProgress(@Param("customerId") Long customerId, @Param("now") Instant now);

  // 오래 밀린 회차부터 준다. 예약마다 다음 회차 하나만 들고 있어, 앞 회차가 끝나야 뒤 회차가 여기에 나온다.
  @Query(
      "select new com.jbank.scheduled.repository.DueRun(s.scheduledTransferId, s.nextDueDate) "
          + "from ScheduledTransfer s "
          + "where s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.ACTIVE "
          + "and s.nextRunAt <= :now order by s.nextRunAt, s.scheduledTransferId")
  List<DueRun> findDue(@Param("now") Instant now, Limit limit);

  // 다른 서버가 실행 중이면 건너뛴다. 찾은 뒤 잠그기 전에 다른 서버가 끝냈거나 고객이 취소했으면 조건에 맞지 않아
  // 아무것도 돌려주지 않는다 — 한 회차가 두 번 실행되지 않는 근거다.
  @Query(
      value =
          "select * from scheduled_transfers where scheduled_transfer_id = :id "
              + "and status = 'ACTIVE' and next_due_date = :dueDate and next_run_at <= :now "
              + "for no key update skip locked",
      nativeQuery = true)
  Optional<ScheduledTransfer> lockForRun(
      @Param("id") Long id, @Param("dueDate") LocalDate dueDate, @Param("now") Instant now);

  @Modifying
  @Query(
      "update ScheduledTransfer s "
          + "set s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.CANCELLED, "
          + "s.nextDueDate = null, s.updatedAt = :now "
          + "where s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.PENDING_OTP "
          + "and s.otpExpiresAt <= :now")
  int cancelExpired(@Param("now") Instant now);

  // 시작된 예약과 아직 인증할 수 있는 예약만 보여준다. 인증하지 않고 끝난 것은 등록된 적이 없는 예약이다.
  @Query(
      "select s from ScheduledTransfer s where s.customerId = :customerId and "
          + "(s.activatedAt is not null or "
          + "(s.status = com.jbank.scheduled.domain.ScheduledTransferStatus.PENDING_OTP "
          + "and s.otpExpiresAt > :now))")
  Page<ScheduledTransfer> findVisible(
      @Param("customerId") Long customerId, @Param("now") Instant now, Pageable pageable);
}
