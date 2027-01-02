# 검토 기록

## 검토 범위

작업 시작 커밋 `e782361` 이후의 변경 전체. 요구사항 REQ-01~21, 적용 기준은 `task.md`의 표와 같다.

## 독립 검증 결과

### 1회차: 수정 필요

verifier의 실제 응답이다(저장소 절대 경로만 상대 경로로 바꾸고 제목 단계를 낮췄다).

### core-accounting 결과 리뷰 1/3회차

- 모드: 결과 리뷰, 최초 1회. 작업 ID: `core-accounting`
- 대상 snapshot: `063bc04216eeae35f5ae495aac5a2d216c48feaad5911ed5b7530e5c0c63b0e4` (head `549fbce3d681f91d3d5a9054615b4d9997eeb449`, dirty false, 검사 중 변경 없음, 시작 커밋 `e78236173d7ed0e2c6e296120c59c72e0d145dbe`)
- 판정: **수정 필요**. 차단 0건, 중요 2건, 개선 7건
- 읽기만 했다. 명령, 시험, 측정은 실행하지 않았다.

#### 읽은 자료와 적용 기준

- `.claude/tasks/core-accounting/`의 `task.md`, `progress.md`, `plan-review.md`, `evidence/checks.json`, `evidence/verify-002/check-4.log`, `check-5.log`(일부), `logs/`의 perf, e2e, screens, boot-test, ctr-subscription, openapi-check
- 제품 코드, V32·V33, 복구 SQL, 관련 시험, 측정 스크립트, 문서와 ADR, `.claude/checks.json`
- 백엔드 시험 결과 XML (`apps/jbank-api/build/test-results/test`). 시각이 verify-002 실행 구간 안이다.
- 기준: `docs/testing-policy.md`, `docs/testing/`의 backend, frontend, security, performance, devops, e2e
- 적용 ID: BE-01~05·07·08, FE-01~06, SEC-01·02·03·05, PERF-01·02·06·07, OPS-05, E2E 항목. 나머지는 아래 "적용 제외"에서 다룬다.

#### 검사 증거

- `checks.json`: 검사 6개가 모두 exit 0이고 건너뛴 검사가 없다. 명령은 실제 앱 검사다.
- 백엔드: `BUILD SUCCESSFUL in 6m 58s`. 결과 XML에 실패, 오류, 건너뜀이 있는 시험 묶음이 없다.
- 프론트: 21개 묶음, 305개 통과
- e2e 기록: 549fbce jar로 같은 DB에서 2회, 각 36건 통과, 건너뜀 0. 앞선 실패 2건과 원인도 남아 있다.

#### 지적: 중요

##### 중요 1. 계정 내역 조회가 `pending_credits`를 전체 훑는데, 결과 설명과 시험에 드러나지 않는다

- 기준: BE-08, PERF-02, REQ-14, 완료 기준 5·7
  - `task.md` 159행: "표 전체 훑기 없음"
  - `task.md` 202행: "내역 조회는 목표 없이 p95를 기록한다. 운영자 몇 명이 쓰는 조회이고 전체 훑기만 막는다"
- 위치와 근거
  - `logs/perf.md` 288행(최종 측정): 계정 내역 30쪽에서 중앙값 600.1ms, p95 775.1ms, 최대 947.3ms, 표 전체 훑기 `'pending_credits': 9`. 275행의 앞선 측정도 9회다.
  - 같은 문서의 요약표와 본문은 이 9회를 설명하지 않는다.
  - `scripts/perf-closing.py` 121행은 `ledger_entries`만 판정한다.
  - `AdminQueryPlanIntegrationTest`: `LEDGER_LIMITS`에 `pending_credits`가 없고, `fillLedger`는 입금만 넣어 그 표가 비어 있다. 결과 XML에도 `pending_credits`가 한 번도 나오지 않는다. 그래서 TRANSFER_CLEARING 계획까지 통과했지만 이 문제는 잡을 수 없다.
- 영향: 조회 비용이 그날 거래량이 아니라 지금까지의 이체 수에 따라 늘어난다. 합의한 기준을 어기며, 기록만으로는 어긴 사실을 알기 어렵다.
- 원인(추정, 실행 계획으로 확인하지 못함): `accounting_entries` 뷰의 이체 미결제 쪽이 다른 계정 조회에서도 실행되는 것으로 보인다.
- 필요한 수정
  1. 전체 훑기를 없앤다. 예: 계정별로 SQL을 나누거나 줄마다 키로 찾는다.
  2. 실행 계획 시험에 이체와 `pending_credits` 대량 자료, 그 표의 상한을 넣는다.
  3. 내역 조회를 다시 측정하고 전체 훑기 결과를 `perf.md` 표에 적는다.
  - 고치지 않으려면 사용자에게 수치와 영향을 알리고 기준 변경을 승인받아 기록한다. 메인이 임의로 정할 일이 아니다.

##### 중요 2. 계획한 이전 버전 호환 시험 일부가 없고, 뺀 기록도 없다

- 기준: BE-05("구버전 앱 호환 확인"), OPS-05, REQ-19, 완료 기준 2, `task.md` 156행과 175행
- 계획: 이전 버전의 INSERT 문(거래·원장·계약·대사 결과)이 새 스키마에서 성공하고 그 날의 마감이 막힌다. 이전 버전의 가입은 복구 뒤 정기예금이 되고 대사의 정기예금 검사가 정상이다.
- 근거
  - `GlMigrationIntegrationTest`: 이전 방식의 `post()`와 `contract()`는 V32 적용 전이나 V32가 잠금을 기다리는 동안에만 실행된다. 적용 뒤에 실행하는 시험이 없다.
  - `GlRepairIntegrationTest`: 새 코드로 만든 거래에서 은행 쪽 줄을 지우고 종류를 바꿔 흉내 낸다. 복구 뒤 대사를 돌리는 시험이 없다. 첫 시험은 만기 지급까지 해서 정기예금이 0으로 끝난다.
  - 이전 버전 INSERT를 새 스키마에서 확인한 것은 대사 결과뿐이다(`GeneralLedgerCheckIntegrationTest`).
  - `progress.md`에 뺀 이유가 없다.
- 영향: V32는 기존 표에 열을 더하지 않아 실제 결함일 가능성은 낮다. 하지만 배포 직후 이전 버전의 배치가 겹치거나 이전 버전으로 되돌리는 경우의 필수 시나리오에 실행 근거가 없다.
- 필요한 시험: 최신 스키마에 이전 버전의 INSERT 문으로 거래·원장·계약을 넣는다 → 마감 막힘 → 저장소의 복구 SQL 실행 → 마감 → 정기예금 잔액이 계약 원금과 같고 대사 (2)가 정상. 만기 지급 전의 계약을 쓴다.

#### 지적: 개선 (완료를 막지 않음)

1. **복원 안내의 단정** (REQ-21): 운영 절차 5절, docs/11의 36번, ADR, 개발일지는 덤프 복원 뒤 항상 막힌다고 적는다. 새 클러스터의 트랜잭션 번호가 더 작으면 모든 줄이 "마감 때 보였음"으로 판정되어 막히지 않을 수 있다. 추론이며 재현하지 않았다. 이때 복원 뒤 늦게 저장된 줄은 마감이 놓치고 대사 (3)에서야 드러난다. 시험은 번호가 커지는 경우만 다룬다. 문구를 고치거나 작은 번호의 복원을 시험한다.
2. **막힌 날의 늦은 기록** (REQ-13): 건수만 저장하고 목록은 없다. 화면에 "N건"만 나오므로 짧은 설명을 붙인다.
3. **기초잔액의 상태 조건** (REQ-05): 명세는 완료된 거래의 원장만 더하지만 V32의 `customer` CTE에는 상태 조건이 없다. 앱에서 미완료 거래에 원장을 쓰는 경로는 찾지 못해 알려진 영향은 없다.
4. **`DUPLICATE_CUSTOMER_ENTRY`** (REQ-20): 이체가 아닌 거래에 고객 원장이 두 줄인 경우의 시험이 없다.
5. **어드민 거래 목록의 "상품 가입" 이름** (REQ-04, `task.md` 173행): 전용 시험이 없다. 이름표 자체는 `labels.ts` 62행에 있고, e2e가 계정 내역에서 같은 이름표를 확인한다.
6. **REQ-11 잠금 시험**: 실제 마감 대신 바깥 트랜잭션이 같은 잠금을 잡는다. 새 거래의 시각도 오늘이라 "마감한 날에 들어가지 않는다"는 약하게만 확인된다.
7. **진행 기록의 표현**: `progress.md` 29행은 "마감의 전체 훑기를 없앤 뒤"라고 적는다. 최종 측정에서 없어진 것은 `ledger_entries`뿐이고 `transactions` 3회, `pending_credits` 2회, `gl_entries` 1회가 남아 있다(`perf.md` 284~286행). 시간 목표는 충족했으므로 "원장 전체 훑기"로 고친다.

#### REQ별 판정

| REQ | 구현 위치 | 시험·증거 | 판정 |
| --- | --- | --- | --- |
| 01, 02 | `LedgerPosting`, `GlEntryRepository`, 입금·출금·만기 지급 코드, `GlEntry`의 변경 금지 | `GlEntryIntegrationTest` 9건 | 충족 |
| 03 | `ProductService`, `WithdrawalService`, `TransactionRepository.sumCashByAccount` | `CtrDetectionJobIntegrationTest`, `ProductServiceIntegrationTest`, `ctr-subscription.md`(고치기 전 실패 기록) | 충족 |
| 04 | `TransactionHistoryService`, 화면 이름표 | `TransactionHistoryServiceIntegrationTest`, `history.test.tsx`, e2e | 충족 (개선 5) |
| 05 | V32 | `GlMigrationIntegrationTest` 4건 | 충족 (개선 3, 이전 버전 시험은 중요 2) |
| 06~10 | `batch/closing` | `DailyClosingJobIntegrationTest` 30건, `DailyClosingServiceTest` 4건 | 충족 |
| 11 | 마감의 잠금과 읽기 시점 | `DailyClosingJobIntegrationTest` | 충족 (개선 6) |
| 12 | `GeneralLedgerCheckRepository`, V33, 대사 화면 | `GeneralLedgerCheckIntegrationTest` 7건, `AdminBatchIntegrationTest`, 화면 시험 | 충족 |
| 13 | `AdminAccounting*` | `AdminAccountingIntegrationTest` 7건 | 충족 (개선 2) |
| 14 | `AdminAccountingRepository.findEntries` | `AdminAccountingIntegrationTest`, `AdminQueryPlanIntegrationTest`, `perf.md` | 기능은 충족, **전체 훑기 기준 미충족 (중요 1)** |
| 15 | `OperatorSecurityConfig` 82~84행 | `OperatorAccessMatrixIntegrationTest` 5건. 새 경로 3개가 역할 표에 있고 미인증, 고객, 모든 역할로 요청한다 | 충족 |
| 16, 17 | 요약과 화면 | `AdminAccountingIntegrationTest`, `admin-accounting.test.tsx`, `screens.md`, e2e | 충족 |
| 18 | `boot.sh` | `boot-test.md` 32건. 스크립트에서 순서, 막힘 뒤 계속, 막힌 날부터 재시도를 확인 | 충족 |
| 19 | `accounting-repair.sql`, 운영 절차 | `GlRepairIntegrationTest` 10건 | 구현은 명세와 일치, **계획한 시험 일부 없음 (중요 2)** |
| 20 | `findMismatches` | `DailyClosingJobIntegrationTest` | 충족 (개선 4) |
| 21 | 스냅샷 판정 | `DailyClosingLateEntryIntegrationTest` 8건 | 충족 (개선 1) |

#### 요청한 항목의 확인 결과

- **한 문장 저장**: 은행 쪽 줄은 고객 원장 INSERT의 반환값으로 만들어 금액과 시각이 달라질 수 없다. 호출자의 트랜잭션이 필수이고 거래당 한 줄이라는 유일 제약이 있다.
- **완료 상태로 바로 저장**: 같은 요청이 겹칠 때의 복구 경로가 그대로이고, 은행 쪽 저장이 실패하면 전체가 되돌려진다. 10건 동시 요청과 재전송 시험은 입금에만 있다.
- **마감 조회**: 이중 합산이나 누락을 찾지 못했다. 잠금 뒤에 읽기 시점을 잡고, 늦은 금액은 기간 합에서 빼 따로 더하며, 늦은 줄은 모두 저장한다.
- **복구 SQL**: 대상, 고치는 값, 이체에 붙은 줄의 삭제, 막힌 마감이 있어야 한다는 조건, 두 번 실행이 REQ-19와 맞는다.
- **성능 기록**
  - 1명 3회와 20명 6회의 중앙값을 원자료로 다시 계산했고 표와 맞는다.
  - 마감은 7.26, 6.81, 6.89초로 목표 10초 안이다. 자료량과 반복 조건도 승인 내용과 같다.
  - 앞선 미달(1, 2, 4회차와 첫 마감 11.82초)을 숨기지 않았다. 빠진 설명은 중요 1과 개선 7이다.
- **측정한 빌드**: 입금·출금 측정은 커밋 7569708이고, 커밋 제목으로 보면 그 뒤 제품 코드 변경이 없다. 마감과 내역 측정은 7569708 직전 빌드이며, 이 커밋은 제목상 저장 경로만 바꾼다. diff로 확인하지는 못했다.
- **문서**: 개선 1과 7을 빼면 읽은 범위에서 코드와 어긋나는 내용을 찾지 못했다.

#### 적용 제외 항목

FE-07, BE-06, SEC-04·06·07·08, PERF-03·04·05, AI, OPS-05 외의 OPS를 제외한 이유는 타당하다. 새 외부 연동, 공개 화면, 의존성, 인증 방식의 변경이 없고 운영자 조회는 사용자가 적다.

#### 이전 지적 처리

이전 결과 리뷰는 없다. 계획 리뷰의 개선 R1~R6은 모두 반영됐다.

- R1: `DailyClosingServiceTest`의 UNBALANCED 시험과 화면 시험
- R2, R5: `GlRepairIntegrationTest`
- R3: docs/11의 35번
- R4: 빈 목록과 안내 문구
- R6: ADR의 "가입 정의"

#### 확인하지 못한 범위

- 시험, 측정, 실행 계획, e2e의 실제 실행. 모두 남은 기록으로만 판단했다.
- 실제 git diff와 커밋별 내용. 커밋 제목과 현재 파일만 봤다.
- 운영 자료에서의 마이그레이션 결과, 사용자 답변 Q-01~09의 원문
- `check-5.log`의 일부 줄과 check-1·2·3·6 로그의 본문
- 열지 않은 파일: `screens.js`, `components/admin/closing.tsx`, 대사 상세 화면, `openapi.yaml`, 어드민 DTO, `LedgerReconciliationJobIntegrationTest`
- 검색 결과로만 본 파일: docs 01~04·06·10, `docs/runbook/admin.md`, `ProductServiceIntegrationTest`

#### 최종 판정

**수정 필요.** 분개, 마감, 복구의 정합성에서는 결함을 찾지 못했다. 합의한 "표 전체 훑기 없음"을 계정 내역 조회가 지키지 못했고(중요 1), 계획한 필수 호환 시험의 근거가 없다(중요 2). 코드나 시험을 바꾸면 snapshot이 달라지므로 verify를 다시 받고 재리뷰한다. 재리뷰에서는 이 두 건과 회귀를 먼저 본다.
