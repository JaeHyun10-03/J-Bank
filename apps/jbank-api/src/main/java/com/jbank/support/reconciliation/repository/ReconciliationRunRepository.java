package com.jbank.support.reconciliation.repository;

import com.jbank.support.reconciliation.domain.ReconciliationRun;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationRunRepository extends JpaRepository<ReconciliationRun, Long> {

  List<ReconciliationRun> findByRunIdLessThanOrderByRunIdDesc(Long before, Limit limit);

  Optional<ReconciliationRun> findFirstByOrderByRunIdDesc();
}
