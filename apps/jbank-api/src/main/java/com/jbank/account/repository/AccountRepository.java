package com.jbank.account.repository;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import io.micrometer.core.annotation.Timed;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {

  Optional<Account> findByAccountNumber(String accountNumber);

  List<Account> findByCustomerId(Long customerId);

  // 정지 계좌만 담은 부분 인덱스(V27)를 쓰도록 상태를 값이 아니라 SQL에 적는다.
  @Query(value = "select count(*) from accounts where status = 'SUSPENDED'", nativeQuery = true)
  long countSuspended();

  Page<Account> findByCustomerId(Long customerId, Pageable pageable);

  Page<Account> findByCustomerIdAndStatusIn(
      Long customerId, Collection<AccountStatus> statuses, Pageable pageable);

  // 계좌번호로 한 계좌를 잠그고 읽는다. 상품 가입처럼 상태·잔액을 보고 출금까지 이어지는 흐름에서, 계좌를 처음
  // 읽는 쿼리로 써야 한다. 두 계좌를 잠글 때는 계좌번호 오름차순으로 호출해 교착상태를 막는다(FR-TXN-003).
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "findByAccountNumberForUpdate"})
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.accountNumber = :accountNumber")
  Optional<Account> findByAccountNumberForUpdate(@Param("accountNumber") String accountNumber);

  // 입금 반영 워커와 이체 송금 계좌가 잔액을 바꿀 때 쓴다. FOR NO KEY UPDATE는 이체가 수신 계좌에 거는
  // FOR KEY SHARE와 충돌하지 않아, 핫 계좌 반영 중에도 그 계좌로 가는 이체가 줄 서지 않는다(ADR 0012).
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "lockForBalanceUpdate"})
  @Query(
      value = "select * from accounts where account_id = :accountId for no key update",
      nativeQuery = true)
  Optional<Account> lockForBalanceUpdate(@Param("accountId") Long accountId);

  // 이체의 송금 계좌. 잔액을 바꾸므로 NO KEY UPDATE(워커 반영과 같은 모드).
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "lockSenderByAccountNumber"})
  @Query(
      value = "select * from accounts where account_number = :accountNumber for no key update",
      nativeQuery = true)
  Optional<Account> lockSenderByAccountNumber(@Param("accountNumber") String accountNumber);

  // 이체의 수신 계좌. 존재·상태만 확인하고 잔액은 바꾸지 않으므로 KEY SHARE로 읽는다 — 워커 반영·다른 이체의
  // NO KEY UPDATE와 충돌하지 않고 해지·상태 변경의 FOR UPDATE와만 충돌한다(ADR 0012).
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "lockReceiverByAccountNumber"})
  @Query(
      value = "select * from accounts where account_number = :accountNumber for key share",
      nativeQuery = true)
  Optional<Account> lockReceiverByAccountNumber(@Param("accountNumber") String accountNumber);

  @Query(
      value = "select * from accounts where account_id = :accountId for key share",
      nativeQuery = true)
  Optional<Account> lockReceiverById(@Param("accountId") Long accountId);

  // 교착 재현 실험의 for-update 전략(TransferLockStrategy)에서만 쓴다. 송금·수신 계좌 모두 이 모드로 잡으면
  // 서로 충돌해 잠그는 순서가 엇갈릴 때 교착이 난다. 계좌 ID 경로는 같은 SQL인 lockForStatusChange를 쓴다.
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "lockForUpdateByAccountNumber"})
  @Query(
      value = "select * from accounts where account_number = :accountNumber for update",
      nativeQuery = true)
  Optional<Account> lockForUpdateByAccountNumber(@Param("accountNumber") String accountNumber);

  // 해지·상태 변경용. FOR UPDATE는 잔액 갱신(NO KEY UPDATE)과 이체의 수신 계좌 읽기(KEY SHARE) 모두와
  // 충돌해, 검사하는 동안 잔액이 바뀌거나 새 입금이 들어오지 못하게 한다. 이 트랜잭션에서 계좌를 처음 읽는
  // 쿼리여야 한다 — 먼저 findById로 읽어 두면 영속성 컨텍스트가 옛 값을 돌려줘 전체 컬럼 UPDATE가 동시
  // 잔액 갱신을 덮어쓴다(ADR 0012).
  @Query(
      value = "select * from accounts where account_id = :accountId for update",
      nativeQuery = true)
  Optional<Account> lockForStatusChange(@Param("accountId") Long accountId);

  // 해지 전 확인: 아직 반영되지 않은 입금 대기나, 이 계좌로 들어올 OTP 인증 대기 이체가 있는가(ADR 0012).
  // 이체 도메인을 참조하지 않으려고 테이블을 직접 본다.
  @Query(
      value =
          "select exists(select 1 from pending_credits where account_id = :accountId and applied_at is null) "
              + "or exists(select 1 from transactions where to_account_id = :accountId and status = 'PENDING_OTP')",
      nativeQuery = true)
  boolean hasIncomingInProgress(@Param("accountId") Long accountId);

  // 해지 전 확인: 이 계좌로 원금을 돌려받아야 하는 가입 중인 상품이 있는가. 상품 도메인을 참조하지 않으려고
  // 테이블을 직접 본다. 계좌를 FOR UPDATE로 잠근 뒤에 불러야 동시에 진행 중인 가입을 놓치지 않는다.
  @Query(
      value =
          "select exists(select 1 from product_contracts where account_id = :accountId and status = 'ACTIVE')",
      nativeQuery = true)
  boolean hasActiveContract(@Param("accountId") Long accountId);

  // 해지 전 확인: 이 계좌에서 나갈 예약·자동이체가 진행 중인가. 유효시간이 지난 인증 대기는 정리되기 전이라도 세지
  // 않는다. 예약 등록과 인증 확인은 이 계좌를 잠그므로, 계좌를 FOR UPDATE로 잠근 뒤에 부르면 예약을 잠그지 않아도
  // 놓치지 않는다. 예약을 잠그면 예약 → 계좌 순서로 잠그는 실행과 교착이 난다.
  @Query(
      value =
          "select exists(select 1 from scheduled_transfers where from_account_id = :accountId "
              + "and (status = 'ACTIVE' or (status = 'PENDING_OTP' and otp_expires_at > :now)))",
      nativeQuery = true)
  boolean hasScheduledTransfer(
      @Param("accountId") Long accountId, @Param("now") OffsetDateTime now);

  // 입금·출금은 단일 계좌만 잠그면 되므로 accountId 기준 락 조회를 별도로 둔다(FR-TXN-002).
  @Timed(
      value = "db.lock.wait",
      extraTags = {"repository", "account", "method", "findByIdForUpdate"})
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select a from Account a where a.accountId = :accountId")
  Optional<Account> findByIdForUpdate(@Param("accountId") Long accountId);
}
