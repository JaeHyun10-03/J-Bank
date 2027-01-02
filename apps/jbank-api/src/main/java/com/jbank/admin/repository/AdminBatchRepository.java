package com.jbank.admin.repository;

import com.jbank.admin.dto.AdminBatchExecution;
import com.jbank.admin.dto.BatchJobName;
import com.jbank.admin.dto.BatchRunStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Spring Batch가 남긴 실행 기록을 읽는다. 표의 모양은 Spring Batch가 정하므로 엔티티로 만들지 않는다. */
@Repository
public class AdminBatchRepository {

  // 배치 잡의 단일 실행 락이 풀리는 시간과 같다(SingleInstanceJobExecutionListener).
  private static final Duration STALL_AFTER = Duration.ofMinutes(30);

  // infra/compose/host/boot.sh가 부팅할 때 끝나지 않은 실행에 적는 문구.
  private static final String ABANDONED_MESSAGE = "abandoned at boot";

  // 종료 메시지는 스택으로 시작한다. 콜론 뒤의 메시지에는 고객의 값이 섞일 수 있어 맨 앞의 예외 이름만 꺼낸다.
  private static final Pattern ERROR_TYPE =
      Pattern.compile("^([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)+)(?=[:\\s]|$)");

  private static final String SELECT =
      """
      select e.job_execution_id, i.job_name, e.status, e.exit_code, e.exit_message,
             coalesce(e.start_time, e.create_time) as started_at, e.end_time,
             (select p.parameter_value from batch_job_execution_params p
               where p.job_execution_id = e.job_execution_id and p.parameter_name = 'runDate') as run_date
        from batch_job_execution e
        join batch_job_instance i on i.job_instance_id = e.job_instance_id
       where i.job_name in (:jobNames)
      """;

  private final JdbcClient jdbcClient;
  private final Clock clock;

  public AdminBatchRepository(JdbcClient jdbcClient, Clock clock) {
    this.jdbcClient = jdbcClient;
    this.clock = clock;
  }

  /** 잡마다 가장 최근의 실행 한 건. */
  public List<AdminBatchExecution> findLastExecutions() {
    return jdbcClient
        .sql(
            SELECT
                + """
                 and e.job_execution_id in (
                       select max(e2.job_execution_id) from batch_job_execution e2
                         join batch_job_instance i2 on i2.job_instance_id = e2.job_instance_id
                        group by i2.job_name)
                """)
        .param("jobNames", jobNames(null))
        .query(this::map)
        .list();
  }

  /** 최신순. job이 null이면 모든 잡이다. */
  public List<AdminBatchExecution> findExecutions(BatchJobName job, long beforeId, int limit) {
    return jdbcClient
        .sql(
            SELECT
                + " and e.job_execution_id < :beforeId order by e.job_execution_id desc limit :limit")
        .param("jobNames", jobNames(job))
        .param("beforeId", beforeId)
        .param("limit", limit)
        .query(this::map)
        .list();
  }

  /** 잡마다 성공한 실행의 가장 늦은 기준일과 끝난 시각. 건너뛰고 끝난 실행은 성공으로 치지 않는다. */
  public Map<BatchJobName, LastSuccess> findLastSuccesses() {
    return jdbcClient
        .sql(
            """
            select i.job_name, max(p.parameter_value) as run_date, max(e.end_time) as ended_at
              from batch_job_execution e
              join batch_job_instance i on i.job_instance_id = e.job_instance_id
              left join batch_job_execution_params p
                on p.job_execution_id = e.job_execution_id and p.parameter_name = 'runDate'
             where e.status = 'COMPLETED' and e.exit_code <> 'NOOP' and i.job_name in (:jobNames)
             group by i.job_name
            """)
        .param("jobNames", jobNames(null))
        .query(
            (rs, rowNum) ->
                Map.entry(
                    BatchJobName.of(rs.getString("job_name")),
                    new LastSuccess(rs.getString("run_date"), time(rs, "ended_at"))))
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  public record LastSuccess(String runDate, OffsetDateTime endedAt) {}

  private static List<String> jobNames(BatchJobName job) {
    return job != null
        ? List.of(job.jobName())
        : Arrays.stream(BatchJobName.values()).map(BatchJobName::jobName).toList();
  }

  private AdminBatchExecution map(ResultSet rs, int rowNum) throws SQLException {
    OffsetDateTime startedAt = time(rs, "started_at");
    BatchRunStatus status =
        status(
            rs.getString("status"),
            rs.getString("exit_code"),
            rs.getString("exit_message"),
            startedAt);
    return new AdminBatchExecution(
        rs.getString("job_execution_id"),
        BatchJobName.of(rs.getString("job_name")),
        status,
        rs.getString("run_date"),
        startedAt,
        time(rs, "end_time"),
        status == BatchRunStatus.FAILED ? errorType(rs.getString("exit_message")) : null);
  }

  private BatchRunStatus status(
      String status, String exitCode, String exitMessage, OffsetDateTime startedAt) {
    return switch (status) {
      case "COMPLETED" ->
          "NOOP".equals(exitCode) ? BatchRunStatus.NOT_CHECKED : BatchRunStatus.SUCCEEDED;
      case "STARTING", "STARTED", "STOPPING" ->
          startedAt.isBefore(OffsetDateTime.now(clock).minus(STALL_AFTER))
              ? BatchRunStatus.STALLED
              : BatchRunStatus.RUNNING;
      default ->
          ABANDONED_MESSAGE.equals(exitMessage) ? BatchRunStatus.ABANDONED : BatchRunStatus.FAILED;
    };
  }

  private static String errorType(String exitMessage) {
    Matcher matcher = ERROR_TYPE.matcher(exitMessage == null ? "" : exitMessage);
    return matcher.find() ? matcher.group(1) : null;
  }

  // 시간대 없는 열에 배치 JVM의 현지 시각이 들어 있다. 배치는 api와 같은 이미지·같은 설정으로 돌아 시간대가 같다.
  private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
    LocalDateTime value = rs.getObject(column, LocalDateTime.class);
    return value == null ? null : value.atZone(ZoneId.systemDefault()).toOffsetDateTime();
  }
}
