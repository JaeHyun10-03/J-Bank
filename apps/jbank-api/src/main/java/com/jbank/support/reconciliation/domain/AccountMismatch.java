package com.jbank.support.reconciliation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.math.BigDecimal;

/** 캐시 잔액과 원장 합산이 다른 계좌. */
@Embeddable
public record AccountMismatch(
    @Column(name = "account_id", nullable = false) Long accountId,
    @Column(name = "cached_balance", nullable = false, precision = 19, scale = 2)
        BigDecimal cachedBalance,
    @Column(name = "ledger_balance", nullable = false, precision = 25, scale = 2)
        BigDecimal ledgerBalance) {}
