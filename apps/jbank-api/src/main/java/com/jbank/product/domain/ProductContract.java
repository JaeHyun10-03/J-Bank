package com.jbank.product.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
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

@Entity
@Table(name = "product_contracts")
public class ProductContract {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "contract_id")
  private Long contractId;

  @Column(name = "customer_id", nullable = false)
  private Long customerId;

  @Column(name = "product_code", nullable = false, length = 30)
  private String productCode;

  @Column(name = "account_id", nullable = false)
  private Long accountId;

  @Column(name = "subscription_amount", nullable = false, precision = 19, scale = 2)
  private BigDecimal subscriptionAmount;

  @Column(name = "subscribed_at", nullable = false)
  private OffsetDateTime subscribedAt;

  @Column(name = "maturity_at", nullable = false)
  private OffsetDateTime maturityAt;

  // 이 열이 생기기 전에 끝난 계약과 이전 버전이 넣은 계약은 비어 있다.
  @Embedded private ContractTerms terms;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ContractStatus status;

  // 가입 요청의 멱등키. 이 열이 생기기 전의 계약과 이전 버전이 넣은 계약은 비어 있다.
  @Column(name = "idempotency_key", unique = true, length = 64)
  private String idempotencyKey;

  @Column(name = "created_at", nullable = false)
  private OffsetDateTime createdAt;

  protected ProductContract() {}

  public void markMatured() {
    if (status != ContractStatus.ACTIVE) {
      throw new IllegalStateException(
          "허용되지 않는 계약 상태 전이: " + status + " -> " + ContractStatus.MATURED);
    }
    this.status = ContractStatus.MATURED;
  }

  /** 가입 중인 계약을 만든다. 상품의 지금 조건을 계약에 고정한다. */
  public ProductContract(
      Long customerId,
      Product product,
      Long accountId,
      BigDecimal subscriptionAmount,
      OffsetDateTime subscribedAt,
      OffsetDateTime maturityAt,
      String idempotencyKey) {
    this.customerId = customerId;
    this.productCode = product.getProductCode();
    this.terms = ContractTerms.of(product);
    this.accountId = accountId;
    this.subscriptionAmount = subscriptionAmount;
    this.subscribedAt = subscribedAt;
    this.maturityAt = maturityAt;
    this.status = ContractStatus.ACTIVE;
    this.idempotencyKey = idempotencyKey;
    this.createdAt = OffsetDateTime.now();
  }

  public Long getContractId() {
    return contractId;
  }

  public Long getCustomerId() {
    return customerId;
  }

  public String getProductCode() {
    return productCode;
  }

  public Long getAccountId() {
    return accountId;
  }

  public BigDecimal getSubscriptionAmount() {
    return subscriptionAmount;
  }

  public OffsetDateTime getSubscribedAt() {
    return subscribedAt;
  }

  public OffsetDateTime getMaturityAt() {
    return maturityAt;
  }

  public Optional<ContractTerms> getTerms() {
    return Optional.ofNullable(terms);
  }

  public ContractStatus getStatus() {
    return status;
  }

  public OffsetDateTime getCreatedAt() {
    return createdAt;
  }
}
