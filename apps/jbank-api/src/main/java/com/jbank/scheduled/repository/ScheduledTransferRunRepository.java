package com.jbank.scheduled.repository;

import com.jbank.scheduled.domain.RunStatus;
import com.jbank.scheduled.domain.ScheduledTransferRun;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ScheduledTransferRunRepository extends JpaRepository<ScheduledTransferRun, Long> {

  Optional<ScheduledTransferRun> findByScheduledTransferIdAndStatus(
      Long scheduledTransferId, RunStatus status);

  Optional<ScheduledTransferRun> findByScheduledTransferIdAndDueDate(
      Long scheduledTransferId, LocalDate dueDate);

  Page<ScheduledTransferRun> findByScheduledTransferId(Long scheduledTransferId, Pageable pageable);

  // 목록 한 페이지의 마지막 실행 결과를 한 번에 읽는다.
  @Query(
      value =
          "select distinct on (scheduled_transfer_id) * from scheduled_transfer_runs "
              + "where scheduled_transfer_id in (:ids) "
              + "order by scheduled_transfer_id, due_date desc",
      nativeQuery = true)
  List<ScheduledTransferRun> findLatest(@Param("ids") Collection<Long> ids);
}
