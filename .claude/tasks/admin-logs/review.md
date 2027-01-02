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

### 2회차: 수정 필요

verifier의 실제 응답이다(1회차와 같은 방식으로 옮겼다).

### admin-logs 결과 리뷰 2/3회차

- 모드: 결과 리뷰. 작업 ID: admin-logs
- 검증 대상 snapshot: `a8d94053033b2c49f73aa7fbeda8d357f9d49b0290ba9d197b19aac3ce8708b4` (`checks.json`의 head 74ee67f, dirty=false)
- **최종 판정: 수정 필요** (차단 0, 중요 2, 개선 2)
- 1회차 지적 9건 중 7건 해결. S-2는 수정이 새 결함(N-1)을 만들었고, S-7은 커서 경로가 남았다(N-3).
- 모두 읽기로만 확인했다. 명령과 시험은 실행하지 않았고 파일도 바꾸지 않았다.

줄임말
- `BE` = `apps/jbank-api/src/main/java/com/jbank`
- `BT` = `apps/jbank-api/src/test/java/com/jbank`
- `TASK` = `.claude/tasks/admin-logs`

#### 지적

##### 중요

**N-1. `JSON data, line N: `이 든 줄은 그 앞부분을 전혀 가리지 않는다 (S-2 수정으로 생긴 회귀)**
- 기준: REQ-05, SEC-05, 완료 기준 2("가리기 표의 값이 응답에 0건")
- 위치: `BE/admin/log/LogMask.java:92-95`
```java
if (json.find()) {
  return new Masked(line.substring(0, json.end()) + MASK, true);
}
```
- 근거: 이 문구를 찾으면 앞부분을 원문 그대로 붙여 바로 돌아간다. 상세 값, 입력값, 작은따옴표, 번호·토큰 규칙(96~102줄)을 모두 건너뛴다. 코드로 따라간 결과다(실행하지 않음).

| 입력(DB 로그 머리 뒤) | 지금 결과 |
|---|---|
| `DETAIL:  Key (reason)=(홍길동 JSON data, line 1: x) already exists.` | `홍길동`이 남는다 |
| `DETAIL:  parameters: $1 = 'kim01', $2 = 'JSON data, line 1: x'` | `kim01`이 남는다 |
| `LOG:  110-000001-3 JSON data, line 1: x` | 계좌번호가 남는다 |

- `databaseLine`과 `text`가 모두 이 함수를 쓰므로 서버·배치 로그의 메시지와 스택도 같다. 이 갈래가 없으면 세 줄 모두 기존 규칙이 가린다.
- 영향: 메모 같은 고객 입력에 이 문구가 있으면 같은 줄의 다른 값이 운영자에게 보인다. PostgreSQL의 정상 `CONTEXT` 줄은 앞이 `CONTEXT:  `뿐이라 새지 않으므로 흔한 경우는 아니다. 그래도 합의한 표의 값이 그대로 나가고, 이번 수정 전에는 없던 문제라 중요로 본다.
- 필요한 수정: 앞부분에도 나머지 규칙을 모두 적용한 뒤 `***`를 붙인다. `open`은 지금처럼 true로 둔다.
- 필요한 시험: 위 세 줄과, `text()`에서 같은 줄 뒤의 스택이 남는 사례를 `LogMaskTest`에 더한다. 지금의 `CONTEXT` 사례(`LogMaskTest.java:36`)는 앞부분에 값이 없어 이 결함을 잡지 못한다.

**N-2. 코드가 바뀐 뒤 e2e를 다시 돌리지 않았다**
- 기준: 완료 기준 5, E2E-06, `.claude/rules/verification.md`의 "코드·설정·요구사항 변경 후 이전 증거는 재사용하지 않는다"
- 위치: `TASK/logs/e2e.md:15`(대상 `ae33d3d`). 이후 제품 코드가 세 번 바뀌었다(`cca4be5`, `4dd941c`, `ee903a4`).
- 메인의 판단에 대한 의견

| 증거 | 바뀐 코드와의 관계 | 의견 |
|---|---|---|
| e2e | 서버 로그 검색(커서·가리기)과 고액현금거래 조회를 직접 지나간다 | **재실행 필요**. 규칙에 예외가 없다 |
| 로그 검색 성능 | 줄마다 정규식 검사 하나가 늘었다. 기준 3초에 p95 343ms라 결과가 뒤집힐 가능성은 낮다 | 측정 경로가 바뀌었으므로 규칙대로면 재측정 대상. 생략하려면 사용자 동의를 받고 이유를 `perf.md`에 적는다 |
| 이체 비용 | 바뀐 코드가 이체 경로에 없다 | 재사용해도 타당하다 |
| 화면 | 화면 코드와 응답 모양이 그대로다 | 재사용해도 타당하다. `screens.md`에 이유가 적혀 있다 |

- 영향: 실제 Loki와 PostgreSQL을 붙인 통합 시험이 통과해 기능 위험은 작다. 다만 최종 코드에 대한 필수 증거가 비어 있다.
- 필요한 조치: N-1을 고치면 코드가 또 바뀐다. 수정을 모두 마친 최종 코드로 `verify`를 돌리고 e2e를 같은 DB에서 2회 실행해 커밋과 함께 기록한다.

##### 개선

이 항목들만으로는 완료를 막지 않는다.

**N-3. 고액현금거래의 조작한 커서는 날짜 검사를 지나지 않는다 (S-7의 남은 경로)**
- 기준: REQ-13, BE-02
- 위치: `BE/admin/service/AdminCtrReportService.java:51-55`, `BE/global/paging/Cursor.java:47`
- 근거: 범위 검사(42줄)는 `from`·`to`만 본다. 그 뒤 커서의 날짜가 `end`를 대신한다. `-999999999-01-01T00:00Z|1`을 담은 커서는 형식 검사를 통과하고 `end`가 DB 범위를 벗어난다. 같은 날짜의 `from`이 500이었으므로 같은 결과로 추론한다.
- 영향: 커서를 직접 만든 요청에서만 500이 난다. 자료 노출이나 손상은 없다.
- 필요한 수정·시험: 커서 날짜가 `EARLIEST`보다 앞서면 400으로 거절하고 사례를 더한다.

**N-4. 정상 커서를 지키는 시험에 `at == from` 경계가 없다**
- 기준: REQ-04, BE-02
- 위치: `BT/integration/ServerLogIntegrationTest.java:199-232, 276-311`
- 근거: 코드는 `at < from`만 거절해 맞게 동작한다. 나중에 `<=`로 바뀌어도 잡는 시험이 없다.
- 필요한 시험: 기간의 시작과 같은 시각에 여러 줄을 넣고 나눠 받는 사례.

#### 이전 지적별 처리

| 번호 | 판정 | 확인한 내용 |
|---|---|---|
| I-1 | 해결 | `BT/integration/RequestLogIntegrationTest.java:71-72`. 400·404·409를 낸 뒤 JSON 로그 전체에서 `ERROR`를 본다. 같은 시험이 기록 줄의 존재를 먼저 단언해 빈 출력으로 통과하지 않는다 |
| I-2 | 해결 | `TASK/logs/batch-date.md`에 되돌린 커밋, 명령, UTC 2건 실패와 값이 있다. Asia/Seoul은 통과했다 |
| S-1 | 해결 | `BE/admin/log/LogCursor.java:43`. 조작 사례 2건이 400으로 시험된다(`ServerLogIntegrationTest.java:303-304`) |
| S-2 | **부분 해결, 회귀 발생** | 두 형식은 가려진다. N-1 참고 |
| S-3 | 해결 | 옛 문장이 없어졌다 |
| S-4 | 해결 | 개발일지 17줄이 "성공한 단계도 매번 다시 실행"으로 바뀌어 구현과 맞다 |
| S-5 | 해결 | `docs/03_J-Bank_API설계.md:141-142`에 로그 검색 원인이 있다. 429를 `COMMON_008`로 적은 곳은 남아 있지 않다 |
| S-6 | 해결 | `perf.md:7`, `screens.md:3`에 커밋이 있다 |
| S-7 | 대부분 해결 | `from`·`to`는 400이고 시험이 있다. 커서는 N-3 |

#### 요청한 집중 확인

**정상 커서가 새 검사에 걸리는가: 걸리지 않는다.**
- 검색은 `from`을 포함하므로 마지막 줄의 시각은 항상 `from` 이상이다. 같은 시각이면 `at == from`이고 허용된다.
- `from`을 준 경우 커서에도 같은 값이 담긴다. 생략한 경우는 커서의 처음 값을 쓴다.
- `nanos()`가 24시간 미만의 값을 거절하므로 기본 `from`이 음수가 되지 않는다.
- `at`이 `Long.MAX_VALUE`면 `at + 1`이 넘쳐 음수가 되지만 `from >= to`에서 400이 된다. 24시간 제한을 넘는 경로는 찾지 못했다.
- 같은 시각 5줄, 기간을 준 이어 받기 시험이 모두 통과 상태다.

**새 가리기 형식**
- `Token "`, `but found "`: 첫 일치부터 마지막 큰따옴표까지 가리므로 이전보다 덜 가리지 않는다.
- `JSON data, line N:`: 덜 가린다(N-1).
- 스택: 잃지 않는다. 뒤의 줄은 `at …(`, `Caused by:`, `... n`을 만나면 다시 보인다. 같은 줄의 나머지만 가려진다.
- 처리 시간: 새 정규식에 중첩 반복이 없어 폭주 위험을 찾지 못했다.

#### verify 증거

- verify-003: 검사 6개 모두 종료 코드 0, 건너뜀 없음, 검사 중 변경 없음. 명령은 실제 앱 검사다.
- 화면 시험 284건 통과(`check-4.log`), 백엔드 `BUILD SUCCESSFUL`, `:test`는 실제로 실행됐다(`check-5.log`).
- 시험 결과 XML에 실패·오류·건너뜀이 없다. `LogMaskTest`는 73건에서 76건으로 늘어 추가한 3건과 맞다.

#### 적용 제외의 타당성

1회차와 같다. FE-07, BE-07, AI, SEC-06·07, PERF-03·04·05, 나머지 OPS의 제외 이유는 타당하다.

#### REQ별 판정

변경이 없는 항목은 1회차 확인과 verify-003의 통과를 근거로 유지했다.

| REQ | 판정 | 비고 |
|---|---|---|
| 01 | 충족 | 문서의 옛 오류 번호도 정리됨 |
| 02 | 충족 | I-1 해결 |
| 03 | 충족 | S-1 해결 |
| 04 | 충족 | N-4는 시험 보강 제안 |
| 05 | **미충족** | N-1 |
| 06 | 충족 | 변경 없음 |
| 07 | 충족 | 변경 없음 |
| 08 | 충족 | 변경 없음 |
| 09 | 충족 | 변경 없음 |
| 10 | 충족 | 변경 없음 |
| 11 | 충족 | 변경 없음 |
| 12 | 충족 | 변경 없음 |
| 13 | 충족 | N-3은 조작한 커서에 한함 |
| 14 | 충족 | I-2 해결 |
| 15 | 구현 충족, **e2e 증거가 옛 코드 기준** | N-2 |
| 16 | 충족 | 변경 없음 |

불변식 세 가지를 깨는 경로는 찾지 못했다.

#### 확인하지 못한 범위

- N-1과 N-3의 실제 실행 결과. 코드로 추론했다.
- e2e, 화면, 성능, 수집 경로의 실제 실행과 운영 환경의 상태
- I-2의 재현 실행과 "고치기 전 503·500" 재현. 메인의 기록만 봤다.
- 커밋별 diff. 현재 파일과 커밋 이력의 제목만 대조했다.

#### 다음 회차(3/3, 마지막)에 필요한 것

1. N-1 수정과 시험. N-3은 코드를 어차피 고치므로 함께 처리하기를 권한다.
2. 최종 코드의 `verify`와 e2e 2회 결과
3. 로그 검색 성능의 재측정 결과, 또는 생략에 대한 사용자 동의

**최종 판정: 수정 필요**

### 3회차: 수정 필요

verifier의 실제 응답이다(1회차와 같은 방식으로 옮겼다).

### admin-logs 결과 리뷰 3/3회차(마지막)

- 모드: 결과 리뷰. 작업 ID: admin-logs
- 검증 대상 snapshot: `821e6fbdcd49d5f0072f80fec89e5b7e517e9ab3c0f58bb9332333b18baada78` (`checks.json`의 head b8ba522, dirty=false)
- **최종 판정: 수정 필요** (차단 0, 중요 1, 개선 1)
- 2회차 지적 4건 중 N-2·N-3·N-4는 해결됐다. N-1은 지적한 세 줄은 해결됐지만, 더 좁은 조건에서 값이 새는 경로가 남았다(R-1).
- R-1은 제가 2회차에 제안한 수정 방법("앞부분에도 나머지 규칙을 적용")이 부족해서 남은 것이다. 메인은 제안대로 구현했다.
- R-1은 일부러 만든 입력이 아니면 거의 나오지 않는다. 한계로 받아들일지는 사용자가 정할 수 있다(아래 선택지).
- 읽기로만 확인했다. 명령과 시험은 실행하지 않았고 파일도 바꾸지 않았다.

줄임말(저장소 `/home/user/J-Bank` 기준)
- `BE` = `apps/jbank-api/src/main/java/com/jbank`
- `BT` = `apps/jbank-api/src/test/java/com/jbank`
- `TASK` = `.claude/tasks/admin-logs`

#### 지적

##### 중요

**R-1. 값 안에 닫는 기호와 `JSON data, line N: `이 함께 있으면 그 사이의 글자가 보인다 (N-1의 남은 경로)**
- 기준: REQ-05, SEC-05, 완료 기준 2("가리기 표의 값이 응답에 0건")
- 위치: `BE/admin/log/LogMask.java:91-98`. 관련 규칙은 117~123줄, 142~145줄이다.
- 근거
  - 기준 표(`TASK/task.md:64`)는 정해진 문구나 줄 끝이 뒤에 오는 **마지막** `)`까지 가리라고 정했다. `LogMaskTest`도 값 안의 `)`와 `"`를 다룬다(21·31·34줄).
  - 지금은 줄을 JSON 문구에서 먼저 자르고, 앞부분에서만 "마지막 `)`"와 "마지막 `"`"를 찾는다. 진짜 끝이 잘려 나가 값 안의 기호를 끝으로 본다.
  - 코드를 따라간 결과이며 실행하지 않았다.

| 입력(DB 로그 머리 뒤) | 지금 결과 |
|---|---|
| `DETAIL:  Token "홍" 길동 JSON data, line 1: x" is invalid.` | `DETAIL:  Token "***" 길동 JSON data, line 1: ***` |
| `DETAIL:  Key (reason)=(홍) already exists 길동 JSON data, line 1: x) already exists.` | `DETAIL:  Key (reason)=(***) already exists 길동 JSON data, line 1: ***` |

- JSON 갈래가 없으면 두 줄 모두 기존 규칙이 끝까지 가린다. 따라서 1회차 S-2 수정으로 생긴 회귀의 나머지다.
- 영향
  - 한 줄의 고객 값에 닫는 기호와 이 문구가 모두 있어야 한다. 괄호 쪽은 `) already exists` 같은 문구까지 필요하다.
  - 새는 것은 두 표시 사이의 글자뿐이다. 계좌번호·휴대폰·토큰 꼴은 그 사이에 있어도 가려진다.
  - 보는 사람은 로그 권한이 있는 운영자이고 열람이 기록된다.
  - 실제 위험은 작다. 그래도 합의한 표와 구현이 다르고 완료 기준이 0건이라 통과를 권고하지 않는다.
- 필요한 수정: 순서를 바꾼다. 줄 전체에 `maskValues`를 먼저 적용하고, **그 결과**에 JSON 문구가 남아 있으면 그 뒤를 `***`로 바꾸고 `open`을 true로 둔다.
- 필요한 시험
  - 위 두 줄을 `LogMaskTest`에 더한다.
  - 37·38줄의 기대값은 바뀐다. 각각 `Key (reason)=(***) already exists.`와 `$1 = '***', $2 = '***'`가 된다. 중복된 `******`도 없어진다.
  - 36·39줄과 `text()` 사례(100~112줄)의 결과는 그대로여야 한다.

##### 개선

이 항목만으로는 완료를 막지 않는다.

**R-2. 백엔드 시험은 verify-005가 아니라 verify-004에서 실행됐다**
- 기준: `.claude/rules/verification.md`의 "실제 검사 결과를 증거로 사용"
- 위치: `TASK/evidence/verify-005/check-5.log:9`, `TASK/evidence/verify-004/check-5.log:10`
- 근거: verify-005는 `:test UP-TO-DATE`이고 6.5초 만에 끝났다. verify-004(`beae74a`)에서는 `:test`가 실제로 실행돼 4분 16초 걸렸다. 두 번의 snapshot이 같다.
- 영향: 같은 코드의 결과라 증거로는 유효하다. 다만 "verify-005로 다시 실행했다"는 설명은 백엔드 시험에는 맞지 않는다.
- 필요한 수정: 검토 기록에 백엔드 시험의 실제 실행은 verify-004라고 적는다.

#### 이전 지적별 처리

| 번호 | 판정 | 확인한 내용 |
|---|---|---|
| N-1 | **부분 해결** | 지적한 세 줄과 `text()` 사례가 `LogMaskTest.java:37-39, 99-112`에 있고 통과했다. 남은 경로는 R-1 |
| N-2 | 해결 | 아래 "다시 만든 증거" |
| N-3 | 해결 | `BE/admin/service/AdminCtrReportService.java:52-55`가 1900-01-01보다 앞선 커서를 400으로 거절한다. 시험은 `AdminCtrReportIntegrationTest.java:45-46, 55`. 반대로 먼 미래의 커서는 `end`보다 뒤라 쓰이지 않아 DB로 가지 않는다. 정상 커서는 거래일이 1900년 이후라 걸리지 않는다 |
| N-4 | 해결 | `ServerLogIntegrationTest.java:236-259`. `from`과 같은 시각의 3줄을 1줄씩 받는다. 조건이 `<=`로 바뀌면 두 번째 요청이 400이 되어 실패한다 |
| 1회차 I-1·I-2, S-1, S-3~S-6 | 해결 유지 | 이후 변경이 이 부분을 건드리지 않았다 |
| 1회차 S-2 | R-1로 이어짐 | 두 형식 자체는 가려진다 |
| 1회차 S-7 | 해결 | N-3으로 남은 커서 경로까지 막혔다 |

#### 다시 만든 증거

- **verify**
  - verify-004와 005 모두 검사 6개가 종료 코드 0, 건너뜀 없음, 검사 중 변경 없음이다.
  - 화면 시험은 284건 통과했다(verify-005에서 실제 실행).
  - 백엔드 시험 결과 XML에 실패·오류·건너뜀이 없다. 시각은 verify-004의 실행 시간과 맞다.
  - `LogMaskTest`는 76건에서 80건으로 늘어 추가한 4건과 맞다.
- **e2e**: `TASK/logs/e2e.md:177-254`. 34건 2회 연속 통과, 건너뜀 0. 앞 절에 자정 실행의 건너뜀 1건이 보존돼 있다. 원인은 `apps/frontend/e2e/scheduled-transfer.spec.ts:76`의 09:00 조건과 일치한다.
- **로그 검색 성능**: `TASK/logs/perf.md:46-53`. 대상은 `beae74a`, p95 300ms·141ms, 오류 0, 메모리 부족 종료와 재시작 0. 목표 3초 안이다.
- **마지막 코드 변경**: 커밋 이력의 제목으로 보면 제품 코드는 `5c30ad5`, 시험은 `9ed6431`이 마지막이다. 그 뒤는 작업 기록뿐이고 snapshot도 같다.
- **화면과 이체 비용의 재사용**: 타당하다. `4fff940` 뒤에 화면 코드를 바꾼 커밋이 없고, 바뀐 백엔드 코드는 이체 경로에 없다.

#### 적용 제외의 타당성

앞 회차와 같다. FE-07, BE-07, AI, SEC-06·07, PERF-03·04·05, 나머지 OPS의 제외 이유는 타당하다.

#### REQ별 판정

변경이 없는 항목은 1·2회차의 코드 확인에 verify-004·005의 통과를 더해 유지했다.

| REQ | 구현 위치 | 시험과 증거 | 판정 |
|---|---|---|---|
| 01 | `BE/global/exception/ErrorCode.java`, `apps/frontend/lib/domain-error-map.ts` | MalformedRequest, DemoOperator, RedisOutage, `merge-baseline.md` | 충족 |
| 02 | `RequestTraceIdFilter`, `UnexpectedErrorFilter`, `UnexpectedErrorLog`, `GlobalExceptionHandler` | RequestLog 5건, UnexpectedErrorLog 3건, FilterError 2건 | 충족 |
| 03 | `ServerLogService`, `LokiQuery`, `OperatorSecurityConfig` | ServerLog 24건, OperatorAccessMatrix 5건 | 충족 |
| 04 | `LokiClient`, `LogCursor`, `LogLineParser` | ServerLog(N-4 시험 포함), LokiClient 5건 | 충족 |
| 05 | `LogMask` | LogMask 80건, ServerLog | **미충족(R-1)** |
| 06 | `ServerLogService`, `PersonalDataAccess` | ServerLog | 충족 |
| 07 | `LokiClient`, 서버 로그 화면 | ServerLogFailure 10건, 화면 시험 | 충족 |
| 08 | `ServerLogService`의 세마포어 | ServerLogFailure | 충족 |
| 09 | `AdminBatchRepository`, `AdminBatchService` | AdminBatch 9건 | 충족 |
| 10 | `BE/batch/reconciliation`, V30 | LedgerReconciliationJob 13건 | 충족 |
| 11 | `AdminBatchController`, `AdminBatchService` | AdminBatch | 충족 |
| 12 | `AdminSummaryService`, 요약 화면 | AdminBatch, 화면 시험, e2e | 충족 |
| 13 | `AdminCtrReportService`, V31 | AdminCtrReport 3건, AdminQueryPlan 1건 | 충족 |
| 14 | `BankDay`, `CtrDetectionTasklet`, `InterestMaturityJobConfig` | CtrDetectionJob 6건, InterestMaturityJob 13건, `batch-date.md` | 충족 |
| 15 | `apps/frontend/app/admin/(console)`의 새 화면 | `admin-logs.test.tsx`, `screens.md`, `e2e.md` | 충족(화면·e2e는 메인 기록 기준) |
| 16 | V30·V31, Compose, `alloy.alloy`, `docs/runbook/admin.md` | AdminMigration 2건, `pipeline.md` | 충족 |

불변식 세 가지를 깨는 경로는 찾지 못했다.

#### 미해결의 영향과 선택지

남은 것은 R-1 하나다. 리뷰 한도가 끝났으므로 사용자가 정해야 한다.

| 선택지 | 내용 | 장점 | 단점 |
|---|---|---|---|
| **1. 고치고 추가 리뷰 1회(권장)** | `maskLine`의 순서를 바꾸고 시험을 고친다. 허락을 받아 `review-extend`로 1회 늘린다 | 표와 구현이 맞고 규칙이 더 단순해진다 | 코드가 바뀌어 `verify`, e2e 2회, 로그 검색 성능을 다시 돌려야 한다(e2e는 09:00 KST 이후) |
| 2. 한계로 받아들이기 | `task.md`의 가리기 기준과 `docs/11` 29번에 이 경우를 적고 사용자 결정을 남긴다 | 코드 변경이 없다 | 아는 누출 경로가 남는다. 요구사항 변경이라 계획 검증과 추가 리뷰 허락이 필요하다 |
| 3. 보류 | 작업을 대기로 둔다 | 추가 작업이 없다 | 미완료로 남는다 |

#### 확인하지 못한 범위

- R-1의 실제 실행 결과. 코드로 추론했다.
- e2e, 화면, 성능, 수집 경로의 실제 실행과 운영 환경의 상태. 메인의 기록으로만 봤다.
- "고치기 전 네 건 모두 실패"와 "고치기 전 500"의 재현. `progress.md`의 기록만 봤다.
- 커밋별 diff. 현재 파일과 커밋 이력의 제목만 대조했다.

**최종 판정: 수정 필요**

### 4회차: 통과 권고

verifier의 실제 응답이다(1회차와 같은 방식으로 옮겼다).

#### admin-logs 결과 리뷰 4회차

- 모드: 결과 리뷰. 작업 ID: admin-logs
- 검증 대상 snapshot: `bdaaf8d91faeb1e098e83abd9e7c8f2320ed8ea0f1cf6ef325ca422497250219` (`checks.json`의 head e003f30, dirty=false)
- **최종 판정: 통과 권고** (차단 0, 중요 0, 개선 1)
- 3회차의 R-1과 R-2는 해결됐다.
- 질문한 "덜 가려지는 입력"은 하나 있다(T-1). PostgreSQL이 실제로 남기는 모양이 아니고 합의한 가리기 표도 어기지 않아 개선으로 둔다.
- 처리 시간이 크게 늘어나는 입력은 찾지 못했다.
- 읽기로만 확인했다. 명령과 시험은 실행하지 않았고 파일도 바꾸지 않았다.

줄임말(저장소 `/home/user/J-Bank` 기준)
- `BE` = `apps/jbank-api/src/main/java/com/jbank`
- `BT` = `apps/jbank-api/src/test/java/com/jbank`
- `TASK` = `.claude/tasks/admin-logs`

##### 지적

###### 차단·중요

없음.

###### 개선

**T-1. 앞의 값 표시와 진짜 JSON 오류가 한 줄에 함께 있으면 JSON의 끝부분이 보인다**
- 기준: REQ-05, SEC-05
- 위치: `BE/admin/log/LogMask.java:91-96`, 관련 규칙 135~144줄
- 근거: 코드를 따라간 결과이며 실행하지 않았다.

| | 내용 |
|---|---|
| 입력(한 줄) | `Token "x" is invalid. Where: JSON data, line 1: {"memo": 홍길동` |
| 3회차 코드 | `Token "***" is invalid. Where: JSON data, line 1: ***` |
| 지금 코드 | `Token "***": 홍길동` |

- 원인: `Token "`부터 줄의 마지막 큰따옴표까지 가린다. 그 따옴표가 JSON 안의 것이라 JSON 문구까지 지워지고, 뒤를 자르는 단계가 돌지 않는다. 닫히지 않은 작은따옴표가 앞에 있어도 같다.
- 중요로 보지 않은 이유
  - PostgreSQL은 `DETAIL`과 `CONTEXT`를 다른 줄에 쓴다. JDBC 메시지의 `Detail:`과 `Where:`도 다른 줄이다. 이때는 문구가 줄의 앞에 있어 뒤가 모두 가려진다.
  - 나뉜 JSON 조각도 `BE/admin/log/LogLineParser.java:37-40`이 줄바꿈을 되돌린 뒤 가린다.
  - 고객이 값 안에 이 문구를 넣은 경우는 값 전체를 가리는 규칙이 맡는다.
  - 합의한 표(`TASK/task.md:62-72`)에 이 형식이 없고, 모르는 형식의 한계는 `docs/11` 29번에 적혀 있다.
- 필요한 수정: 이번에는 고치지 않기를 권한다. 이 입력은 R-1의 입력과 글자만으로 구분되지 않는다. 막으려면 문구가 든 줄을 첫 값부터 줄 끝까지 가려야 하고, 정상 문구(`is invalid.` 등)도 사라진다. 나중에 한 줄로 합치는 로그 형식이 생기면 그때 바꾸고 위 입력을 시험에 더한다.

##### 집중 확인

**덜 가려지는 입력**

| 경우 | 결과 |
|---|---|
| 줄 앞에 JSON 문구(실제 `CONTEXT:`·`Where:` 줄) | 문구 뒤가 모두 `***`. 값 규칙은 문구보다 뒤에서만 시작하므로 문구를 지우지 못한다 |
| 값 안에 JSON 문구(R-1, N-1) | 값 전체가 가려진다 |
| 값이 닫히지 않은 채 문구가 나옴 | 줄 끝까지 가리고 다음 줄도 가린다 |
| 값 표시와 진짜 JSON 문구가 한 줄 | 일부가 보인다(T-1) |

- 값이 그 줄에서 닫히면 `open`이 이제 false다. 다음 줄은 DB 로그의 통째 가리기나 `text()`의 `DATABASE_ERROR` 조건이 맡아, 실제 DB 오류 형식에서 새로 보이는 줄은 찾지 못했다.

**처리 시간**
- 전에는 문구 앞부분만 값 규칙을 지났고 지금은 줄 전체가 지난다. 문구가 없는 줄은 전부터 전체가 지났으므로 새로운 최악의 경우는 아니다.
- 추가되는 `JSON_INPUT` 검사는 고정된 글자 뒤의 숫자만 읽어 길이에 비례한다. 괄호 찾기도 줄을 한 번 거꾸로 훑는다.
- 10만 자 시험(`BT/admin/log/LogMaskTest.java:170-205`)은 통과했다. JSON 문구를 반복한 입력은 이 시험에 없다.

##### 이전 지적별 처리

| 번호 | 판정 | 확인한 내용 |
|---|---|---|
| R-1 | 해결 | `LogMask.java:93-95`가 줄 전체를 먼저 가린다. 지적한 두 줄은 `LogMaskTest.java:39-40`, 바뀐 기대값은 37·38줄에 있다. 36·41줄과 `text()` 사례(102~114줄)의 기대값도 코드와 맞다. 시험은 80건에서 82건으로 늘어 더한 2건과 맞다 |
| R-2 | 해결 | `TASK/progress.md:41`에 verify-004가 실제 실행이라고 적혀 있다. verify-007은 `:test`가 실제로 돌았다 |
| N-1 | 해결 | R-1로 남은 경로까지 막혔다 |
| N-2 | 해결 유지 | 바뀐 코드로 e2e와 검색 성능을 다시 쟀다 |
| N-3, N-4, 1회차 지적 | 해결 유지 | 커밋 제목으로 보면 3회차 뒤의 제품·시험 변경은 `6d15bf6`, `4527b26` 둘뿐이고 이 부분과 무관하다 |

##### 증거

- **verify-007**
  - 검사 6개 모두 종료 코드 0, 건너뜀 없음, 검사 중 변경 없음. 명령은 `.claude/checks.json`의 실제 앱 검사와 같다.
  - 백엔드: `BUILD SUCCESSFUL in 6m 31s`. 시험 결과 XML에 실패·오류·건너뜀이 없고, 확인한 XML의 시각은 이 실행 시간 안이다.
  - 화면 시험: 20개 묶음, 284건 통과.
- **verify-006**: `checks.json`이 없고, 끊긴 이유가 `TASK/progress.md:44`에 있다.
- **e2e**: `TASK/logs/e2e.md:256-333`. `e003f30`으로 34건 2회 연속 통과, 건너뜀 0. 시작 시각이 verify 종료 뒤다.
- **로그 검색 성능**: `TASK/logs/perf.md:55-62`. p95 471ms·289ms, 오류 0, 메모리 부족 종료와 재시작 0. 목표 3초 안이다. 앞보다 느려진 것을 환경 차이로 본 설명은 타당하다. 걸리는 줄이 없는 검색은 가리기를 거치지 않는데도 함께 느려졌다.
- **화면 확인과 이체 비용의 재사용**: 타당하다. 이번 변경은 `LogMask`와 그 시험뿐이다.

##### 적용 제외의 타당성

앞 회차와 같다. FE-07, BE-07, AI, SEC-06·07, PERF-03·04·05, 나머지 OPS의 제외 이유는 타당하다.

##### REQ별 판정

REQ-05는 이번에 코드를 다시 확인했다. 나머지는 1~3회차의 코드 확인에 verify-007 통과를 더해 유지했다.

| REQ | 구현 위치 | 시험과 증거 | 판정 |
|---|---|---|---|
| 01 | `BE/global/exception/ErrorCode.java`, `apps/frontend/lib/domain-error-map.ts` | MalformedRequest 4건, DemoOperator 7건, RedisOutage 1건, `merge-baseline.md` | 충족 |
| 02 | `RequestTraceIdFilter`, `UnexpectedErrorFilter`, `UnexpectedErrorLog`, `GlobalExceptionHandler` | RequestLog 5건, UnexpectedErrorLog 3건, FilterError 2건 | 충족 |
| 03 | `ServerLogService`, `LokiQuery`, `OperatorSecurityConfig` | ServerLog 24건, OperatorAccessMatrix 5건 | 충족 |
| 04 | `LokiClient`, `LogCursor`, `LogLineParser` | ServerLog, LokiClient 5건 | 충족 |
| 05 | `LogMask`, `LogLineParser` | LogMask 82건, ServerLog, `pipeline.md` | 충족(T-1은 개선) |
| 06 | `ServerLogService`, `PersonalDataAccess` | ServerLog | 충족 |
| 07 | `LokiClient`, 서버 로그 화면 | ServerLogFailure 10건, 화면 시험 | 충족 |
| 08 | `ServerLogService`의 세마포어 | ServerLogFailure | 충족 |
| 09 | `AdminBatchRepository`, `AdminBatchService` | AdminBatch 9건 | 충족 |
| 10 | `BE/batch/reconciliation`, V30 | LedgerReconciliationJob 13건 | 충족 |
| 11 | `AdminBatchController`, `AdminBatchService` | AdminBatch | 충족 |
| 12 | `AdminSummaryService`, 요약 화면 | AdminBatch, 화면 시험, e2e | 충족 |
| 13 | `AdminCtrReportService`, V31 | AdminCtrReport 3건, AdminQueryPlan 1건 | 충족 |
| 14 | `BankDay`, `CtrDetectionTasklet`, `InterestMaturityJobConfig` | CtrDetectionJob 6건, InterestMaturityJob 13건, `batch-date.md` | 충족 |
| 15 | `apps/frontend/app/admin/(console)`의 새 화면 | `admin-logs.test.tsx`, `screens.md`, `e2e.md` | 충족(화면·e2e는 메인 기록 기준) |
| 16 | V30·V31, Compose, `alloy.alloy`, `docs/runbook/admin.md` | AdminMigration 2건, `pipeline.md` | 충족 |

불변식 세 가지를 깨는 경로는 찾지 못했다.

##### 확인하지 못한 범위

- T-1의 실제 실행 결과. 코드로 추론했다. PostgreSQL·JDBC가 상세를 줄마다 나눈다는 것도 일반 지식이며 이번에 재현하지 않았다.
- e2e, 화면, 성능, 수집 경로의 실제 실행과 운영 환경의 상태. 메인의 기록으로만 봤다.
- 성능 측정이 e2e와 겹치지 않았는지. `perf.md`에 측정 시각이 없다. 겹쳤더라도 결과는 목표 안이다.
- "고치기 전 4건 실패"의 재현. `progress.md`의 기록만 봤다.
- 커밋별 diff. 현재 파일과 커밋 이력의 제목만 대조했다.

**최종 판정: 통과 권고**

## 요구사항별 검증

대상 snapshot: `bdaaf8d91faeb1e098e83abd9e7c8f2320ed8ea0f1cf6ef325ca422497250219`. 줄임말은 위 4회차와 같다(`BE` = `apps/jbank-api/src/main/java/com/jbank`).

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `BE/global/exception/ErrorCode.java`, `apps/frontend/lib/domain-error-map.ts` | MalformedRequest 4건, DemoOperator 7건, RedisOutage 1건, `merge-baseline.md`. `evidence/verify-007` | 통과 |
| REQ-02 | `RequestTraceIdFilter`, `UnexpectedErrorFilter`, `UnexpectedErrorLog`, `GlobalExceptionHandler` | RequestLog 5건, UnexpectedErrorLog 3건, FilterError 2건. `evidence/verify-007` | 통과 |
| REQ-03 | `ServerLogService`, `LokiQuery`, `OperatorSecurityConfig` | ServerLog 24건, OperatorAccessMatrix 5건. `evidence/verify-007` | 통과 |
| REQ-04 | `LokiClient`, `LogCursor`, `LogLineParser` | ServerLog, LokiClient 5건. `evidence/verify-007` | 통과 |
| REQ-05 | `LogMask`, `LogLineParser` | LogMask 82건, ServerLog, `pipeline.md`. `evidence/verify-007` | 통과 |
| REQ-06 | `ServerLogService`, `PersonalDataAccess` | ServerLog. `evidence/verify-007` | 통과 |
| REQ-07 | `LokiClient`, 서버 로그 화면 | ServerLogFailure 10건, 화면 시험. `evidence/verify-007` | 통과 |
| REQ-08 | `ServerLogService`의 세마포어 | ServerLogFailure. `evidence/verify-007` | 통과 |
| REQ-09 | `AdminBatchRepository`, `AdminBatchService` | AdminBatch 9건. `evidence/verify-007` | 통과 |
| REQ-10 | `BE/batch/reconciliation`, V30 | LedgerReconciliationJob 13건. `evidence/verify-007` | 통과 |
| REQ-11 | `AdminBatchController`, `AdminBatchService` | AdminBatch. `evidence/verify-007` | 통과 |
| REQ-12 | `AdminSummaryService`, 요약 화면 | AdminBatch, 화면 시험, e2e. `evidence/verify-007` | 통과 |
| REQ-13 | `AdminCtrReportService`, V31 | AdminCtrReport 3건, AdminQueryPlan 1건. `evidence/verify-007` | 통과 |
| REQ-14 | `BankDay`, `CtrDetectionTasklet`, `InterestMaturityJobConfig` | CtrDetectionJob 6건, InterestMaturityJob 13건, `batch-date.md`. `evidence/verify-007` | 통과 |
| REQ-15 | `apps/frontend/app/admin/(console)`의 새 화면 | `admin-logs.test.tsx`, `screens.md`, `e2e.md`. `evidence/verify-007` | 통과 |
| REQ-16 | V30·V31, Compose, `alloy.alloy`, `docs/runbook/admin.md` | AdminMigration 2건, `pipeline.md`. `evidence/verify-007` | 통과 |

## 남긴 것

- T-1(개선): 값 표시와 진짜 JSON 오류가 한 줄에 함께 있으면 JSON의 끝부분이 보일 수 있다. PostgreSQL과 JDBC는 둘을 다른 줄에 적어 실제 로그에서는 나오지 않는다. 막으면 정상 문구까지 사라져 고치지 않았다.
- 화면 확인과 이체 비용은 최종 커밋에서 다시 재지 않았다. 바뀐 코드가 그 경로에 없다.
