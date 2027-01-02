package com.jbank.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

/** 계약 하나에 돈을 돌려준 기록. 한 계약에 하나뿐이고 남긴 뒤에는 바꾸지 않는다. */
@Entity
@Table(name = "contract_payouts")
public class ContractPayout {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "payout_id")
  private Long payoutId;

  @Column(name = "contract_id", nullable = false, unique = true, updatable = false)
  private Long contractId;

  @Enumerated(EnumType.STRING)
  @Column(name = "payout_type", nullable = false, length = 20, updatable = false)
  private PayoutType payoutType;

  @Column(name = "principal", nullable = false, precision = 19, scale = 2, updatable = false)
  private BigDecimal principal;

  // 이자를 예전에 지급하고 원금만 남은 계약이면 이자의 다섯 값이 모두 비어 있다.
  @Column(name = "applied_rate", precision = 7, scale = 6, updatable = false)
  private BigDecimal appliedRate;

  @Column(name = "held_days", updatable = false)
  private Integer heldDays;

  @Column(name = "gross_interest", precision = 19, scale = 2, updatable = false)
  private BigDecimal grossInterest;

  @Column(name = "income_tax", precision = 19, scale = 2, updatable = false)
  private BigDecimal incomeTax;

  @Column(name = "local_income_tax", precision = 19, scale = 2, updatable = false)
  private BigDecimal localIncomeTax;

  @Column(name = "account_id", nullable = false, updatable = false)
  private Long accountId;

  @Column(name = "paid_at", nullable = false, updatable = false)
  private OffsetDateTime paidAt;

  @Column(name = "principal_transaction_id", nullable = false, unique = true, updatable = false)
  private Long principalTransactionId;

  @Column(name = "interest_transaction_id", unique = true, updatable = false)
  private Long interestTransactionId;

  @Column(name = "idempotency_key", unique = true, length = 64, updatable = false)
  private String idempotencyKey;

  protected ContractPayout() {}

  /**
   * @param interest 함께 지급한 이자. 이자를 예전에 지급한 계약이면 null이다.
   * @param interestTransactionId 이자가 0원이라 거래가 없으면 null이다.
   * @param idempotencyKey 배치가 지급했으면 null이다.
   */
  public ContractPayout(
      ProductContract contract,
      PayoutType payoutType,
      DepositInterest interest,
      Long accountId,
      OffsetDateTime paidAt,
      Long principalTransactionId,
      Long interestTransactionId,
      String idempotencyKey) {
    this.contractId = contract.getContractId();
    this.payoutType = payoutType;
    this.principal = contract.getSubscriptionAmount();
    if (interest != null) {
      this.appliedRate = interest.appliedRate();
      this.heldDays = interest.heldDays();
      this.grossInterest = interest.gross();
      this.incomeTax = interest.incomeTax();
      this.localIncomeTax = interest.localIncomeTax();
    }
    this.accountId = accountId;
    this.paidAt = paidAt;
    this.principalTransactionId = principalTransactionId;
    this.interestTransactionId = interestTransactionId;
    this.idempotencyKey = idempotencyKey;
  }

  public Long getContractId() {
    return contractId;
  }

  public PayoutType getPayoutType() {
    return payoutType;
  }

  public BigDecimal getPrincipal() {
    return principal;
  }

  /** 이 지급에 들어 있는 이자. 이자를 예전에 지급하고 원금만 준 지급이면 비어 있다. */
  public Optional<DepositInterest> getInterest() {
    return grossInterest == null
        ? Optional.empty()
        : Optional.of(
            new DepositInterest(appliedRate, heldDays, grossInterest, incomeTax, localIncomeTax));
  }

  /** 고객이 받은 총액. 원금에 세금을 뗀 이자를 더한 금액이다. */
  public BigDecimal getTotal() {
    return principal.add(getInterest().map(DepositInterest::net).orElse(BigDecimal.ZERO));
  }

  public Long getAccountId() {
    return accountId;
  }

  public OffsetDateTime getPaidAt() {
    return paidAt;
  }

  public Long getPrincipalTransactionId() {
    return principalTransactionId;
  }

  public Optional<Long> getInterestTransactionId() {
    return Optional.ofNullable(interestTransactionId);
  }

  public String getIdempotencyKey() {
    return idempotencyKey;
  }
}
