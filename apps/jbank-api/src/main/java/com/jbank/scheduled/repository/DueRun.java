package com.jbank.scheduled.repository;

import java.time.LocalDate;

/** 실행할 때가 된 회차. */
public record DueRun(Long scheduledTransferId, LocalDate dueDate) {}
