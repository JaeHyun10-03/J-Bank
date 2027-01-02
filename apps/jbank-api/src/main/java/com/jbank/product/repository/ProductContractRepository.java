package com.jbank.product.repository;

import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.ProductContract;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductContractRepository extends JpaRepository<ProductContract, Long> {

  Optional<ProductContract> findByIdempotencyKey(String idempotencyKey);

  Page<ProductContract> findByCustomerId(Long customerId, Pageable pageable);

  // 이자 계산·만기 처리 배치가 기준일까지 만기가 도래한 계약을 페이지 단위로 읽는다(구현계획 W5).
  // exclusiveUpperBound는 기준일 다음날 자정이라 기준일 당일 만기까지 포함한다.
  // 처리 중 ACTIVE → MATURED 전환으로 페이지가 줄어 누락되지 않도록 상태로 필터링하지 않는다.
  Page<ProductContract> findByMaturityAtLessThan(
      OffsetDateTime exclusiveUpperBound, Pageable pageable);

  // 엔티티로 읽으면 이 트랜잭션에서 먼저 읽은 값이 그대로 나온다. 계좌를 잠근 뒤의 상태는 값으로 읽는다.
  @Query("select c.status from ProductContract c where c.contractId = :contractId")
  ContractStatus findStatus(@Param("contractId") Long contractId);

  /**
   * 가입 중인 계약을 끝낸다. 읽어 둔 상태가 아니라 DB의 상태로 판단하고 그 행을 잠근다. 다른 길로 먼저 지급된 계약이면 기다린 뒤 0을 돌려준다. 계좌를 먼저 잠그고
   * 불러야 교착이 없다.
   */
  @Modifying
  @Query(
      "update ProductContract c set c.status = :status where c.contractId = :contractId "
          + "and c.status = com.jbank.product.domain.ContractStatus.ACTIVE")
  int finishIfActive(@Param("contractId") Long contractId, @Param("status") ContractStatus status);

  // 가입할 때 계좌에서 돈이 실제로 빠진 계약만 골라낸다. 나머지는 지급을 보류한다. 가입 출금의 정의는 회계와 같은
  // is_subscription이다. 키로 그 계약의 거래를 먼저 찾아 계약마다 인덱스를 한 번만 본다.
  @Query(
      value =
          "select c.contract_id from product_contracts c "
              + "join transactions t on t.idempotency_key = 'SUBSCRIBE-' || c.contract_id "
              + "and t.from_account_id = c.account_id "
              + "where c.contract_id in (:contractIds) and is_subscription("
              + "t.transaction_type, t.idempotency_key, t.from_account_id, t.amount)",
      nativeQuery = true)
  Set<Long> findPaidIn(@Param("contractIds") Collection<Long> contractIds);

  /**
   * 고객이 아직 받지 못한 계약. 예전 만기 배치가 이자만 주고 끝낸 계약과, 만기일이 됐지만 가입 계좌가 해지돼 배치가 지급하지 못하는 계약이다. 지급 보류 계약도 들어
   * 있으므로 {@link #findPaidIn}으로 따로 거른다.
   *
   * @param exclusiveUpperBound 오늘의 다음 날 첫 순간. 만기 배치와 같은 기준이다.
   */
  @Query(
      value =
          "select c.contract_id from product_contracts c where c.customer_id = :customerId and ("
              + "(c.status = 'MATURED' "
              + "and not exists (select 1 from contract_payouts p where p.contract_id = c.contract_id) "
              // 고객이 이 키를 먼저 쓴 적이 있을 수 있어 거래의 종류까지 본다.
              + "and not exists (select 1 from transactions t "
              + "where t.idempotency_key = 'PRINCIPAL-' || c.contract_id "
              + "and t.transaction_type = 'MATURITY_PRINCIPAL')) "
              + "or (c.status = 'ACTIVE' and c.maturity_at < :exclusiveUpperBound "
              + "and exists (select 1 from accounts a "
              + "where a.account_id = c.account_id and a.status = 'CLOSED')))",
      nativeQuery = true)
  Set<Long> findUnpaidIds(
      @Param("customerId") Long customerId,
      @Param("exclusiveUpperBound") OffsetDateTime exclusiveUpperBound);
}
