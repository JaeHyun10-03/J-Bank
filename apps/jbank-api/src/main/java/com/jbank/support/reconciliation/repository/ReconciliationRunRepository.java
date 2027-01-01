package com.jbank.support.reconciliation.repository;

import com.jbank.support.reconciliation.domain.ReconciliationRun;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, Long> {}
