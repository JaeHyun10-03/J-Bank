package com.jbank.transfer.repository;

import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionStatus;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.RecipientResponse;
import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

// API-010 조회는 필터 조합이 많아 TransactionHistoryService가 Specification으로 동적으로 짠다.
public interface TransactionRepository
    extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

  Optional<Transaction> findByIdempotencyKey(String idempotencyKey);

  // 만료 대기 거래 정리 스케줄러가 쓰는 조회다. ERD 3절 부분 인덱스(status, created_at)와
  // 조건이 일치한다.
  List<Transaction> findByStatusAndCreatedAtBefore(TransactionStatus status, OffsetDateTime cutoff);

  // OTP 검증·만료 대기 거래 정리가 같은 거래를 동시에 취소하지 않도록 잠근다(FR-AUTH-003).
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Transaction t where t.transactionId = :transactionId")
  Optional<Transaction> findByIdForUpdate(@Param("transactionId") Long transactionId);

  // 송금 화면의 최근 받는 계좌. 받는 계좌마다 가장 최근 이체만 남긴다. 내 계좌와 지금 거래할 수 없는 계좌는 고를 수
  // 없으므로 뺀다. 고객 자신의 이체만 읽는다(V13 from_account_id 인덱스).
  @Query(
      "select new com.jbank.transfer.dto.RecipientResponse(a.accountNumber, c.name) "
          + "from Transaction t join Account a on a.accountId = t.toAccountId "
          + "join Customer c on c.customerId = a.customerId "
          + "where t.fromAccountId in "
          + "(select own.accountId from Account own where own.customerId = :customerId) "
          + "and t.transactionType = com.jbank.transfer.domain.TransactionType.TRANSFER "
          + "and t.status = com.jbank.transfer.domain.TransactionStatus.COMPLETED "
          + "and a.customerId <> :customerId "
          + "and a.status = com.jbank.account.domain.AccountStatus.ACTIVE "
          + "group by a.accountId, a.accountNumber, c.name "
          + "order by max(t.transactionId) desc")
  List<RecipientResponse> findRecentRecipients(@Param("customerId") Long customerId, Limit limit);

  // 운영자의 계좌별 거래. 보낸 것과 받은 것을 OR로 묶으면 거래가 적은 계좌에서 전체를 거꾸로 훑을 수 있다. 각각
  // V13 인덱스로 필요한 건수만 읽은 뒤 합친다.
  @Query(
      value =
          "select * from ("
              + "(select * from transactions where from_account_id = :accountId and transaction_id < :before"
              + " order by transaction_id desc limit :size) "
              + "union "
              + "(select * from transactions where to_account_id = :accountId and transaction_id < :before"
              + " order by transaction_id desc limit :size)) t "
              + "order by transaction_id desc limit :size",
      nativeQuery = true)
  List<Transaction> findNewestByAccount(
      @Param("accountId") Long accountId, @Param("before") Long before, @Param("size") int size);

  // 거래내역 한 페이지에 나온 상대 계좌들의 번호와 예금주를 한 번에 읽는다.
  @Query(
      "select new com.jbank.transfer.repository.AccountHolder("
          + "a.accountId, a.accountNumber, c.name) "
          + "from Account a join Customer c on c.customerId = a.customerId "
          + "where a.accountId in :accountIds")
  List<AccountHolder> findHolders(@Param("accountIds") Collection<Long> accountIds);

  // 고액현금거래 판별 배치(구현계획 W5)가 하루치 입금·출금(현금성 거래) 합계를 계좌별로 집계할 때 쓴다.
  // 상품 가입은 현금이 오간 거래가 아니다. 가입을 SUBSCRIPTION으로 나누기 전에는 WITHDRAWAL로 적었으므로 키·계좌·금액이 계약과
  // 같은 출금도 뺀다. 키만 보면 안 된다 — 키 형식을 제한하기 전에는 고객이 같은 키로 다른 금액을 출금할 수 있었다.
  // DEPOSIT은 toAccountId만, WITHDRAWAL은 fromAccountId만 채워지므로 coalesce로 묶는다.
  @Query(
      "select new com.jbank.transfer.repository.AccountCashTotal("
          + "coalesce(t.fromAccountId, t.toAccountId), sum(t.amount)) "
          + "from Transaction t "
          + "where t.transactionType in (com.jbank.transfer.domain.TransactionType.DEPOSIT, "
          + "com.jbank.transfer.domain.TransactionType.WITHDRAWAL) "
          + "and t.status = com.jbank.transfer.domain.TransactionStatus.COMPLETED "
          + "and t.processedAt >= :startOfDay and t.processedAt < :endOfDay "
          + "and not (t.idempotencyKey like 'SUBSCRIBE-%' and exists ("
          + "select 1 from ProductContract c "
          + "where t.idempotencyKey = concat('SUBSCRIBE-', cast(c.contractId as string)) "
          + "and c.accountId = t.fromAccountId and c.subscriptionAmount = t.amount)) "
          + "group by coalesce(t.fromAccountId, t.toAccountId)")
  List<AccountCashTotal> sumCashByAccount(
      @Param("startOfDay") OffsetDateTime startOfDay, @Param("endOfDay") OffsetDateTime endOfDay);

  // 이상거래 탐지 배치(구현계획 W7, FR-SUP-003)가 하루치 완료된 이체를 한 번에 읽어
  // 세 룰(단일 임계금액·짧은 시간 반복·심야 고액)을 자바 쪽에서 계산한다 — "짧은 시간
  // 내 반복"은 계좌별로 시간순 정렬한 슬라이딩 윈도우가 필요해 SQL 집계만으론 안 된다.
  List<Transaction>
      findByTransactionTypeAndStatusAndProcessedAtBetweenOrderByFromAccountIdAscProcessedAtAsc(
          TransactionType transactionType,
          TransactionStatus status,
          OffsetDateTime startOfDay,
          OffsetDateTime endOfDay);
}
