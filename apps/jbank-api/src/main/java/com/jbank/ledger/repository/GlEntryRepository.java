package com.jbank.ledger.repository;

import com.jbank.ledger.domain.GlEntry;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 고객 원장과 같이 추가만 한다. 수정·삭제 메서드를 의도적으로 노출하지 않는다. */
public interface GlEntryRepository extends Repository<GlEntry, Long> {

  /**
   * 고객 원장 한 줄과 그 상대가 되는 은행 쪽 기록을 한 문장으로 저장한다. 계좌를 잠근 채 DB를 한 번 덜 오가고, 둘 중 하나만 남을 수 없다. 금액과 시각은 저장한
   * 고객 원장에서 옮겨 두 기록이 어긋날 수 없다.
   *
   * @param withholdingTax 고객에게 주기 전에 뗀 세금. 상대 계정에는 이만큼 더한 금액을, 예수금에는 이 금액을 적는다. 0원이면 예수금 줄이 없다.
   */
  @Modifying
  @Query(
      nativeQuery = true,
      value =
          """
          with customer as (
              insert into ledger_entries (account_id, transaction_id, entry_type, amount,
                  balance_after_snapshot, occurred_at, created_at)
              values (:accountId, :transactionId, :entryType, :amount, :balanceAfter, :occurredAt, :createdAt)
              returning transaction_id, entry_type, amount, occurred_at
          )
          insert into gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
          select transaction_id, cast(:account as varchar),
                 case entry_type when 'DEBIT' then 'CREDIT' else 'DEBIT' end,
                 amount + cast(:withholdingTax as numeric), occurred_at
          from customer
          union all
          select transaction_id, 'WITHHOLDING_TAX', entry_type, cast(:withholdingTax as numeric), occurred_at
          from customer
          where cast(:withholdingTax as numeric) > 0
          """)
  void saveWithCustomerEntry(
      @Param("accountId") Long accountId,
      @Param("transactionId") Long transactionId,
      @Param("entryType") String entryType,
      @Param("amount") BigDecimal amount,
      @Param("balanceAfter") BigDecimal balanceAfter,
      @Param("occurredAt") OffsetDateTime occurredAt,
      @Param("createdAt") OffsetDateTime createdAt,
      @Param("account") String account,
      @Param("withholdingTax") BigDecimal withholdingTax);
}
