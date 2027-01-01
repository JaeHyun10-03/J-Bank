# 검토 기록

## 검토 범위

작업 시작 커밋 `9948a0f` 이후의 변경 전체. 요구사항 REQ-01~16, 적용 기준은 `task.md`의 표와 같다.

## 독립 검증 결과

### 1회차: 수정 필요

verifier의 실제 응답이다(저장소 절대 경로만 상대 경로로 바꾸고 제목 단계를 낮췄다).

### admin-logs 결과 리뷰 1/3회차

- 모드: 결과 리뷰. 작업 ID: admin-logs
- 검증 대상 snapshot: `deccc794564c07433287545f476ce7b0da67fa941c3222765c09e316160d6e3a` (`checks.json`의 head 549ea61)
- **최종 판정: 수정 필요** (차단 0, 중요 2, 개선 7)
- 제품 코드에서 완료를 막는 결함은 찾지 못했다. 중요 2건은 명세가 정한 시험과 확인 기록이 빠진 것이다.
- 모두 읽기로만 확인했다. 명령과 시험은 실행하지 않았고 파일도 바꾸지 않았다.

아래 경로의 줄임말
- `BE` = `apps/jbank-api/src/main/java/com/jbank`
- `BT` = `apps/jbank-api/src/test/java/com/jbank`
- `TASK` = `.claude/tasks/admin-logs`

#### 지적

##### 중요

**I-1. 400·404·409에 오류 로그가 없다는 시험이 없다**
- 기준: REQ-02, BE-02, 완료 기준 2
- 위치: `TASK/task.md:81`, `TASK/task.md:156`, `BT/integration/RequestLogIntegrationTest.java:42-70`, `BT/integration/UnexpectedErrorLogIntegrationTest.java`
- 근거
  - 156줄은 "400·404·409에는 오류 로그가 없다"를 이 두 시험에서 확인하기로 정했다.
  - `RequestLogIntegrationTest`는 세 상태를 모두 내지만 요청 기록 로거의 줄만 세고 `MARK` 글자만 본다. `ERROR` 줄이 생겨도 통과한다.
  - `UnexpectedErrorLogIntegrationTest`가 `ERROR`가 없음을 보는 것은 연결이 끊긴 경우뿐이다.
  - `GlobalExceptionHandlerTest`와 `MalformedRequestIntegrationTest`에도 오류 등급을 보는 단언이 없다.
- 영향: 지금 동작은 명세와 맞는 것으로 읽힌다. `BE/global/exception/GlobalExceptionHandler.java`의 400·404·409 처리기는 로그를 남기지 않는다. 다만 나중에 이 요청들이 오류 로그를 남겨도 시험이 잡지 못한다.
- 필요한 수정과 시험: `성공과_거절_모두_…` 시험의 끝에 전체 출력에서 `/log/level`이 `ERROR`인 줄이 0건이라는 단언을 더하고 `verify`를 다시 실행한다.

**I-2. REQ-14의 "고치기 전 코드에서 실패하는 것을 먼저 확인"한 기록이 없다**
- 기준: REQ-14, E2E-06, BE-01
- 위치: `TASK/task.md:164`
- 근거
  - `progress.md`, `logs/*.md`, 개발일지에서 이 확인의 결과를 찾지 못했다. `task.md:23`은 원인을 적은 것이고 실패를 확인한 결과는 아니다.
  - 같은 요구가 있는 REQ-10은 `task.md:20`에 재현 결과가 있어 충족으로 본다.
- 영향: 시험이 원래 결함을 잡는다는 합의한 근거가 비어 있다. 시험은 UTC와 Asia/Seoul을 모두 돌리므로 고치기 전 코드라면 UTC에서 실패할 것으로 보이지만, 이것은 추론이다.
- 필요한 수정과 시험: 이미 확인했다면 명령과 결과를 기록한다. 하지 않았다면 고치기 전 코드에 `CtrDetectionJobIntegrationTest`와 `InterestMaturityJobIntegrationTest`의 시간대 시험을 돌려 UTC의 실패를 적는다.

##### 개선

이 항목들만으로는 완료를 막지 않는다.

| 번호 | 기준 | 위치 | 근거와 영향 | 필요한 수정·시험 |
|---|---|---|---|---|
| S-1 | REQ-03, SEC-03 | `BE/admin/log/ServerLogService.java:89,97`, `BE/admin/log/LogCursor.java:40` | 커서의 `from`을 범위 검사 없이 쓴다. `Long.MIN_VALUE` 근처로 조작하면 `to - from`이 넘쳐 음수가 되고 24시간 제한을 통과한다. 로그 권한이 있는 운영자만 할 수 있고 5초·동시 2건 제한과 가리기는 그대로라 영향이 작다 | `Math.subtractExact`를 쓰거나 `from`의 범위를 검사한다. 조작한 커서가 400인 시험 |
| S-2 | REQ-05, SEC-05 | `BE/admin/log/LogMask.java:32-39` | PostgreSQL JSON 오류의 `DETAIL: Token "값" is invalid.`와 `CONTEXT: JSON data, line 1: …`을 가리지 않는다. 기준 표에 없는 형식이고 재현하지 않은 추론이다 | 두 형식을 더하고 `LogMaskTest`에 사례 추가 |
| S-3 | 문서 사실 | `docs/04_J-Bank_화면플로우차트.md:25` | "서버 로그와 배치·고액현금거래 현황 화면은 아직 없다"가 남아 있다. 같은 문서 11줄, 329~337줄과 모순된다 | 문장을 고친다 |
| S-4 | 문서 사실 | `docs/devlog/2027-01-01_어드민로그와배치현황.md:17` | 대사를 "실행마다 다른 번호를 붙이고" 고쳤다고 적었다. 실제는 `allowStartIfComplete(true)`이고 번호를 붙이지 않는다 | 실제 방법으로 고친다 |
| S-5 | 문서 사실 | `docs/03_J-Bank_API설계.md:141-142` | 공통 오류 표의 COMMON_010·011 원인에 로그 검색이 없다. API-044 절(977~978줄)에는 있다 | 원인을 더한다 |
| S-6 | PERF-01 | `TASK/logs/perf.md`, `TASK/logs/screens.md` | 로그 검색 측정과 화면 확인에 커밋 식별값이 없어 어느 코드의 결과인지 바로 알 수 없다 | 커밋을 적는다 |
| S-7 | REQ-13, BE-02 | `BE/admin/service/AdminCtrReportService.java` | 아주 먼 연도(`+999999999-12-31` 등)는 DB 날짜 범위를 넘어 500이 될 수 있다. 추론이며 시험이 없다 | 재현해 보고 맞으면 400으로 거절하는 시험 추가 |

S-3과 S-4는 요청에서 사실 일치를 확인해 달라고 한 문서라 이번에 함께 고치기를 권한다.

#### 메인이 알린 사실의 확인

1. **한 시간씩 찾기**: 결함을 찾지 못했다.
   - 시간 경계에 빠짐과 중복이 없고, 5초 제한 하나를 전체가 함께 쓴다.
   - 앞의 글자 찾기(`ERROR|FATAL|PANIC`, 경고는 `WARN` 추가)는 뒤의 정규식이 맞는 줄을 모두 포함한다.
   - 경계 시험과 합산 시간 시험이 있다. 이어 받기에서는 S-1만 남는다.
2. **`ProductionWebLogLevel`**: 제품 결함을 가린 수정이 아니라고 판단한다. TRACE를 켜는 시험이 실제로 있고, 제품 설정에는 웹 로그를 올리는 곳이 없다.
3. **`admin.spec.ts`**: 166줄은 결론 저장 뒤 창이 닫히기를 기다린다. 뒤의 상태·메모 단언은 그대로여서 검사를 약하게 하지 않는다.
4. **이체 비용의 `f`**: `perf.md`에 원인(서버를 끌 때 남은 미반영 입금 26건)과 재확인(차변 = 대변, 미반영 0)이 있다. 설명은 앞뒤가 맞지만 원본 DB는 볼 수 없다.
5. **e2e·화면·성능**: 메인의 기록으로만 확인했다. `perf-logs.py`와 `pipeline-check.sh`는 실제 API를 부르고 기준에 미달하면 실패로 끝난다.

#### 집중 항목

- **검색식 주입**: 입력을 항상 따옴표로 감싸고 대상 서비스를 고정해 주입 경로를 찾지 못했다.
- **체험·고객 접근과 열람 기록**: 서버 로그는 세 역할만 허용하고 체험은 서비스에서도 막는다. 기록에 실패하면 결과가 나가지 않는다.
- **대사**
  - 이체 원장만 비교하고 미반영 입금을 더한다. 결과 표에 계좌 외래 키가 없어 계좌를 잠그지 않는다.
  - "이체와 겹쳐도 오탐 0건"은 `LedgerReconciliationJobIntegrationTest:417`이 대사 도중 입금 반영을 끼워 넣어 확인한다.
  - 함께 적힌 `ConcurrentLedgerReconciliationScenarioTest`는 이체가 끝난 뒤 합만 비교하고 배치를 돌리지 않으므로 이 항목의 근거가 아니다.
- **KST 경계, 배치 상태, 503과 빈 결과의 구분**: 명세와 맞다.
- **`docs/runbook/admin.md`, ADR 0020, docs/02·11**: 사실 오류를 찾지 못했다. docs/03·04는 S-3, S-5를 본다.

#### verify 증거

- `checks.json`: 검사 6개 모두 종료 코드 0, 건너뜀 없음, 검사 중 변경 없음. 명령은 실제 앱 검사다.
- verify-002의 화면 시험은 284건 통과, 백엔드는 `BUILD SUCCESSFUL`이다. 시험 결과 XML에 실패·오류·건너뜀이 없다.
- verify-001의 실패 5건(782건 중)은 보존돼 있다.

#### 적용 제외의 타당성

FE-07, BE-07, AI, SEC-06·07, PERF-03·04·05, 나머지 OPS의 제외 이유는 타당하다.

#### REQ별 판정

| REQ | 구현 위치 | 시험과 증거 | 판정 |
|---|---|---|---|
| 01 | `BE/global/exception/ErrorCode.java`, 프론트 오류 문구 | Malformed, DemoOperator, RedisOutage, 화면 시험, `merge-baseline.md`. 충돌 표시 검색 0건 | 충족 |
| 02 | `RequestTraceIdFilter`, `UnexpectedErrorFilter`, `UnexpectedErrorLog`, `GlobalExceptionHandler` | RequestLog, UnexpectedErrorLog, FilterError | 구현 충족, **시험 누락(I-1)** |
| 03 | `ServerLogService`, `LokiQuery`, `OperatorSecurityConfig` | ServerLog, OperatorAccessMatrix | 충족(S-1) |
| 04 | `LokiClient`, `LogCursor`, `LogLineParser` | ServerLog, LokiClient | 충족 |
| 05 | `LogMask` | LogMask 73건, ServerLog, `pipeline.md` | 충족(S-2) |
| 06 | `ServerLogService`, `PersonalDataAccess` | ServerLog | 충족 |
| 07 | `LokiClient`, 서버 로그 화면 | ServerLogFailure, 화면 시험 | 충족 |
| 08 | `ServerLogService`의 세마포어 | ServerLogFailure | 충족 |
| 09 | `AdminBatchRepository`, `AdminBatchService` | AdminBatch | 충족 |
| 10 | `BE/batch/reconciliation`, V30 | LedgerReconciliationJob 13건, AdminMigration | 충족 |
| 11 | 대사 결과 조회 | AdminBatch | 충족 |
| 12 | `AdminSummaryService`, 요약 화면 | AdminBatch, 화면 시험 | 충족 |
| 13 | `AdminCtrReportService`, V31 | AdminCtrReport, AdminQueryPlan(10만 건, 전체 훑기 없음) | 충족(S-7) |
| 14 | `BankDay`, `CtrDetectionTasklet`, `InterestMaturityJobConfig` | CtrDetectionJob, InterestMaturityJob(시간대 두 가지) | 구현 충족, **확인 기록 누락(I-2)** |
| 15 | `apps/frontend/app/admin/(console)`의 새 화면 | `admin-logs.test.tsx`, `screens.md`, `e2e.md` | 충족(화면·e2e는 메인 기록 기준) |
| 16 | V30·V31, compose, alloy, `docs/runbook/admin.md` | AdminMigration, `pipeline.md` | 충족 |

불변식 세 가지를 깨는 경로는 찾지 못했다.

#### 확인하지 못한 범위

- e2e, 화면 확인, 성능, 수집 경로의 실제 실행과 운영 환경의 상태
- check-1·2·3·6의 로그 본문, check-5의 150~194줄. 종료 코드만 확인했다.
- `perf-transfer.py`, `DemoOperatorIntegrationTest` 전체, 커밋 메시지. I-2의 확인 결과가 커밋 메시지에 있다면 보지 못했다.
- S-2와 S-7의 실제 동작

이전 결과 지적: 첫 회차라 없음.

다음 회차에는 I-1의 단언과 새 verify 결과, I-2의 기록을 먼저 확인하면 된다.
