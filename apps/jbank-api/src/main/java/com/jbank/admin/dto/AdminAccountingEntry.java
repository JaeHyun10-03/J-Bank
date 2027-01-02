package com.jbank.admin.dto;

import com.jbank.ledger.domain.EntryType;
import com.jbank.transfer.domain.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** 한 계정의 내역 한 줄. 고객을 알 수 있는 값은 없다. */
public record AdminAccountingEntry(
    String entryId,
    OffsetDateTime occurredAt,
    String transactionId,
    TransactionType transactionType,
    EntryType entryType,
    BigDecimal amount,
    @Schema(description = "앞 구간의 시각으로 늦게 들어온 기록인가") boolean late) {}
