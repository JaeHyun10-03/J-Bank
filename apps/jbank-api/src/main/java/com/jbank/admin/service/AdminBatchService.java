package com.jbank.admin.service;

import com.jbank.admin.dto.AdminBatchExecution;
import com.jbank.admin.dto.AdminBatchJob;
import com.jbank.admin.dto.AdminReconciliation;
import com.jbank.admin.dto.AdminReconciliationDetail;
import com.jbank.admin.dto.BatchJobName;
import com.jbank.admin.dto.ReconciliationState;
import com.jbank.admin.repository.AdminBatchRepository;
import com.jbank.admin.repository.AdminBatchRepository.LastSuccess;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.support.reconciliation.domain.ReconciliationRun;
import com.jbank.support.reconciliation.repository.ReconciliationRunRepository;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 배치 실행과 원장 대사 결과의 조회. 이름·연락처·계좌번호가 없어 열람을 기록하지 않는다. */
@Service
public class AdminBatchService {

  private final AdminBatchRepository batchRepository;
  private final ReconciliationRunRepository reconciliationRunRepository;

  public AdminBatchService(
      AdminBatchRepository batchRepository,
      ReconciliationRunRepository reconciliationRunRepository) {
    this.batchRepository = batchRepository;
    this.reconciliationRunRepository = reconciliationRunRepository;
  }

  /** 실행한 적이 없는 잡도 빼지 않는다. 목록에 없으면 돌지 않는다는 것을 알 수 없다. */
  @Transactional(readOnly = true)
  public List<AdminBatchJob> getJobs() {
    Map<BatchJobName, AdminBatchExecution> last =
        batchRepository.findLastExecutions().stream()
            .collect(Collectors.toMap(AdminBatchExecution::job, Function.identity()));
    Map<BatchJobName, LastSuccess> successes = batchRepository.findLastSuccesses();
    return Arrays.stream(BatchJobName.values())
        .map(
            job -> {
              LastSuccess success = successes.getOrDefault(job, new LastSuccess(null, null));
              return new AdminBatchJob(job, last.get(job), success.runDate(), success.endedAt());
            })
        .toList();
  }

  @Transactional(readOnly = true)
  public CursorPage<AdminBatchExecution> getExecutions(BatchJobName job, String cursor, int size) {
    return CursorPage.of(
        batchRepository.findExecutions(job, before(cursor), size + 1),
        size,
        execution -> Cursor.of(Long.parseLong(execution.executionId())),
        Function.identity());
  }

  @Transactional(readOnly = true)
  public CursorPage<AdminReconciliation> getReconciliations(String cursor, int size) {
    return CursorPage.of(
        reconciliationRunRepository.findByRunIdLessThanOrderByRunIdDesc(
            before(cursor), Limit.of(size + 1)),
        size,
        run -> Cursor.of(run.getRunId()),
        AdminReconciliation::from);
  }

  @Transactional(readOnly = true)
  public AdminReconciliationDetail getReconciliation(Long runId) {
    return reconciliationRunRepository
        .findById(runId)
        .map(AdminReconciliationDetail::from)
        .orElseThrow(() -> new DomainException(ErrorCode.COMMON_004_NOT_FOUND));
  }

  long countFailedJobs() {
    return batchRepository.findLastExecutions().stream()
        .filter(execution -> execution.status().isFailure())
        .count();
  }

  ReconciliationState lastReconciliationState() {
    return reconciliationRunRepository
        .findFirstByOrderByRunIdDesc()
        .map(ReconciliationRun::hasProblem)
        .map(problem -> problem ? ReconciliationState.PROBLEM : ReconciliationState.OK)
        .orElse(ReconciliationState.NO_RECORD);
  }

  private static long before(String cursor) {
    Cursor parsed = Cursor.parseId(cursor);
    return parsed == null ? Long.MAX_VALUE : parsed.id();
  }
}
