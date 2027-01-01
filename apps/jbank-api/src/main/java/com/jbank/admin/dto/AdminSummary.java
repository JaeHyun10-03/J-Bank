package com.jbank.admin.dto;

/** 운영자가 처음 보는 할 일의 건수. */
public record AdminSummary(
    long openSuspiciousTransactions, long pendingReleaseRequests, long suspendedAccounts) {}
