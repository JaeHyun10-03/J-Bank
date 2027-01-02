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

### 1회차의 처리

중요 2건과 개선 7건을 모두 고쳤다. 무엇을 어떻게 고쳤는지는 `progress.md`, 커밋은 `549fbce` 이후다.

### 2회차: 통과 권고

verifier의 실제 응답이다(저장소 절대 경로만 상대 경로로 바꾸고 제목 단계를 낮췄다).

### core-accounting 결과 리뷰 2/3회차

- 모드: 결과 리뷰, 재리뷰 1번째. 작업 ID: `core-accounting`
- 대상 snapshot: `d52e3aa85ae6335f29a62079075f71205df527ac73fc4207a205f1183361de23` (verify-005, 검사 당시 head `77379df8ff41f142e4732f37b3a8c2a6d48ae062`, dirty false, 검사 중 변경 없음)
- 현재 head: `3fa41244aea7aca3efb831bf9b8a4e7cd81df74d`. 검사 뒤의 커밋 3개(5c325e4, a0972bf, 3fa4124)는 제목이 모두 `chore(harness)`다. snapshot은 `.claude/tasks`에서 task.md만 포함한다. 해시를 다시 계산하지는 못했다.
- 최종 판정: **통과 권고**
- 차단 0건, 중요 0건, 개선 6건(완료를 막지 않음)
- 읽기만 했다. 명령, 시험, 측정은 실행하지 않았다.

#### 1회차 지적의 해결 여부

| 지적 | 판정 | 확인한 근거 |
| --- | --- | --- |
| 중요 1. 계정 내역이 `pending_credits` 전체를 읽음 | 해결 | 아래 설명 |
| 중요 2. 이전 버전 호환 시험 | 해결 | 아래 설명 |
| 개선 1. 번호가 더 작은 DB로 복원 | 해결. 문구는 새 개선 3 | `DailyClosingRepository.java:100-101`, `DailyClosingLateEntryIntegrationTest.java:161-166`. 한계는 `docs/runbook/accounting.md:108` |
| 개선 2. 막힌 날의 늦은 기록 안내 | 해결 | `accounting/[closingId]/page.tsx:63-68`, `admin-accounting.test.tsx:166-170` |
| 개선 3. 기초잔액의 완료 조건 | 해결. 남은 점은 새 개선 2 | `V32__create_general_ledger.sql:161` |
| 개선 4. `DUPLICATE_CUSTOMER_ENTRY` 시험 | 해결 | `DailyClosingJobIntegrationTest.java:169`, 결과 XML 32행 |
| 개선 5. 어드민 거래 목록의 "상품 가입" | 해결 | `admin-work.test.tsx:69-77` |
| 개선 6. 실제 마감을 멈춰 세운 시험 | 해결 | `DailyClosingJobIntegrationTest.java:327-367` |
| 개선 7. progress.md의 표현 | 해결 | `progress.md:29` "마감의 원장 전체 훑기" |

**중요 1**
- `AdminAccountingRepository.java:206-228`이 계정마다 필요한 표만 읽는다. 이체 미결제는 이체마다 키로 찾는다. `pending_credits.transaction_id`가 UNIQUE라(V18:6) `limit 1`이 금액을 빠뜨리지 않고, 계정의 정의도 뷰(V32:121-132)와 같다.
- 시험은 `pending_credits` 50만 줄과 15번 되풀이 조회를 포함한다(`AdminQueryPlanIntegrationTest.java:147-157, 183-184`).
- 결과 XML의 내역 조회 계획은 시각 인덱스나 키 조회뿐이다. `pending_credits`는 이체 미결제 조회에만 나온다.
- 성능 기록은 네 표 모두 0회다(`perf.md:347`). 스크립트도 네 표를 판정한다(`perf-closing.py:121`). 처음의 누락은 `perf.md:71-72`에 적혀 있다.

**중요 2**
- `GlRepairIntegrationTest.java:69-106`이 최신 스키마에 이전 방식의 INSERT로 입금, 출금, 계약, 가입, 이체를 넣는다.
- 이어서 막힘(3건) → 저장소의 복구 SQL → 마감 → 대사 순서로 확인한다. 만기 전 계약이라 정기예금 50,000원이 남고, `timeDepositMatched`가 참, `hasProblem`이 거짓이다.
- 대사 결과의 이전 INSERT는 `GeneralLedgerCheckIntegrationTest.java:140-148`이 따로 확인한다.

#### 추가 변경의 회귀 확인

결함을 찾지 못했다.

- **인자 3개의 `entry_visible_in`**: 32비트 번호를 64비트로 바꾸는 식과 기준값(`pg_snapshot_xmax`)이 인자 2개짜리와 같다. 마감은 REPEATABLE READ라 한 트랜잭션 안에서 값이 바뀌지 않는다.
- **`closing_transactions`**: `closing_entries`에 있는 거래를 모두 담는다. 원장과 은행 쪽 기록은 거래를 외래 키로 참조하므로 내부 조인으로 빠지는 줄이 없다. 늦은 기록의 거래도 들어간다.
- **`offset 0`**: 거르는 순서만 고정하고 조건은 같다. 원장이 없는 거래와 반영 표시만 있는 입금의 시험이 그대로 통과했다.
- **번호 비교로 막기**: 같은 DB에서는 저장한 번호가 지금보다 클 수 없어 정상 마감을 막지 않는다. 마감 시험 전체와 e2e의 마감 2건이 통과했다.
- **잠금 시험**: 마감이 읽기를 끝내고 `daily_closing_balances`에서 기다리는 동안 입금, 출금, 이체, 반영이 2초 안에 끝난다. 이 거래들은 다음 마감의 금액(100/50/10050)에만 들어간다.

#### 검사 증거

- **verify-005**: 검사 6개 모두 exit 0, 건너뜀 없음. 백엔드 로그의 `:test`에 UP-TO-DATE 표시가 없고 8분 20초 걸렸다.
- **백엔드 881건은 맞다**: 결과 XML 128개의 시험 수를 직접 더했다. 실패, 오류, 건너뜀은 모두 0이고, 시각(10:18:43~10:26:52 UTC)이 verify-005 실행 구간 안이다.
- **verify-003, 004**: 003은 `checks.json`이 없고, 004는 `:test UP-TO-DATE`다. 설명과 맞다.
- **프론트**: 21개 묶음, 307건 통과
- **e2e**: 36건씩 2회 통과 기록. 실패나 건너뜀 표시가 없다.
- **마감 성능**: 최종 9.57, 8.68, 7.76초로 기준 10초 안이다. 번갈아 잰 중앙값 9.15 → 6.72초는 원자료로 다시 계산해 맞았다. 10.14초 미달과 중간 측정도 남아 있다. 여유는 작다.
- **거래 성능을 다시 재지 않은 것**: 타당하다. verify-002와 005의 변경 통계에서 거래를 저장하는 파일(`LedgerPosting`, `GlEntryRepository`, 입금, 출금, 만기 지급)의 줄 수가 같고, 커밋 제목에도 저장 경로 변경이 없다.

#### 새 지적: 모두 개선

1. **개발일지의 마감 시간이 옛 값이다** (PERF-02 기록)
   - 근거: `docs/devlog/2027-01-02_복식부기와일마감.md:37`은 "6.8~7.3초"인데 최종은 7.76~9.57초다(`perf.md:17`).
   - 영향: 성능 여유가 실제보다 크게 보인다.
   - 고칠 방향: "7.8~9.6초"로 바꾼다.
2. **완료 조건이 기초잔액에만 있다** (REQ-05)
   - 조건: 완료되지 않은 거래에 원장이 있는 DB에 적용할 때. 앱에서 그런 자료가 생기는 경로는 찾지 못했다.
   - 근거: V32:161은 완료된 거래만 더하지만, 마감의 재계산(`DailyClosingRepository.java:81-86`)과 대사(`GeneralLedgerCheckRepository.java:38-42`)는 상태를 보지 않고 모두 더한다.
   - 영향: 첫 마감이 `CLOSED_PERIOD_CHANGED`로 막히고, 안내는 실제 원인이 아닌 백업 복원을 가리킨다. 잘못 더하지는 않는다.
   - 고칠 방향: 배포 전 확인(운영 절차 1절)에 완료되지 않은 거래의 원장이 0건인지 보는 조회를 더한다. 이 조건의 전용 시험도 없다.
3. **"복원한 뒤의 첫 마감은 막힌다"는 단정이 남았다** (REQ-21)
   - 근거: `docs/11` 215행, ADR 0021의 54행.
   - 조건: 복원한 뒤 첫 마감 전에 거래가 쌓여 번호가 저장한 번호를 넘으면 첫 마감도 막히지 않을 수 있다. 추론이며 재현하지 않았다.
   - 고칠 방향: 운영 절차 108행의 표현이 정확하므로 두 문서를 그에 맞춘다.
4. **V32의 주석이 실제 사용과 다르다**
   - 근거: V32:146은 인자 2개짜리를 "몇 줄만 비교하는 곳에서 쓴다"고 적었지만, 대사(`GeneralLedgerCheckRepository.java:36`)는 기초잔액 이전의 기록 전체에 쓴다.
   - 영향: 결과는 같고 대사에는 시간 목표가 없다.
   - 고칠 방향: 주석을 고치거나 대사도 인자 3개짜리를 쓴다.
5. **마감과 내역을 잰 코드의 식별값이 없다** (PERF-01)
   - 근거: `perf.md:3`은 적용 후를 `7569708`로만 적는다. 최종 마감 측정은 그 뒤에 고친 코드다.
   - 고칠 방향: 마감과 내역의 최종 측정에 해당 커밋을 적는다.
6. **실행 계획 시험의 `pending_credits` 줄 수가 0으로 찍힌다** (BE-08)
   - 근거: 결과 XML 211행 등. 되풀이마다의 평균(약 0.5줄)이 0으로 반올림된 값에 횟수를 곱한 것으로 보인다.
   - 영향: 키 조회에서는 50,000줄 상한이 작동하지 않는다. 전체 훑기는 `Seq Scan` 검사와 한 번에 읽는 계획의 줄 수로 잡히므로 중요 1의 회귀는 막는다.
   - 고칠 방향: 줄 수 대신 반복 횟수도 상한에 넣는다.

1~4번은 `.claude/tasks` 밖의 파일이라 고치면 snapshot이 달라져 verify와 리뷰를 다시 받아야 한다. 지금 고칠지 다음 작업으로 넘길지는 메인이 사용자와 정하면 된다.

#### 요구사항별 검증

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `LedgerPosting`, `GlEntryRepository`, 입금·출금·만기 지급 | `GlEntryIntegrationTest` 9건 | 통과 |
| REQ-02 | `GlEntry`, `LedgerEntryImmutabilityGuard` | `GlEntryIntegrationTest`, `LedgerEntryImmutabilityGuardTest` 2건 | 통과 |
| REQ-03 | `ProductService`, `WithdrawalService`, `TransactionRepository.sumCashByAccount` | `CtrDetectionJobIntegrationTest` 9건, `ProductServiceIntegrationTest` 12건, `logs/ctr-subscription.md` | 통과 |
| REQ-04 | `TransactionHistoryService`, `transaction-history.tsx:30`, `labels.ts:62` | `TransactionHistoryServiceIntegrationTest` 14건, `history.test.tsx`, `admin-work.test.tsx:69` | 통과 |
| REQ-05 | V32:153-200 | `GlMigrationIntegrationTest` 4건 | 통과 |
| REQ-06 | `DailyClosingService`, `DailyClosingRepository.sumByAccount` | `DailyClosingJobIntegrationTest` 31건 | 통과 |
| REQ-07 | `DailyClosingService:61-94`, `DailyClosingTasklet:42-53` | `DailyClosingJobIntegrationTest`, `DailyClosingServiceTest` 4건 | 통과 |
| REQ-08 | `DailyClosingRepository.lock`, V32의 유일 인덱스 | `DailyClosingJobIntegrationTest`의 재실행과 동시 실행 | 통과 |
| REQ-09 | `DailyClosingTasklet:36-40`, `DailyClosingService:47-50` | `DailyClosingJobIntegrationTest`의 10분 경계, 오늘과 앞날, 앞선 날 | 통과 |
| REQ-10 | `sumByAccount`의 이체 미결제 | `DailyClosingJobIntegrationTest`의 자정을 넘긴 이체, 적용 전 이체 | 통과 |
| REQ-11 | `DailyClosingService:39` REPEATABLE READ, 잠금 범위 | `DailyClosingJobIntegrationTest.java:327-367` | 통과 |
| REQ-12 | `GeneralLedgerCheckRepository`, V33, 대사 상세 화면 | `GeneralLedgerCheckIntegrationTest` 7건, `LedgerReconciliationJobIntegrationTest` 13건, 화면 시험 | 통과 |
| REQ-13 | `AdminAccountingController`, `AdminAccountingRepository` | `AdminAccountingIntegrationTest` 7건, 화면 시험 | 통과 |
| REQ-14 | `AdminAccountingRepository.java:152-228` | `AdminAccountingIntegrationTest`, `AdminQueryPlanIntegrationTest` 2건, `perf.md:347` | 통과 |
| REQ-15 | `OperatorSecurityConfig:82-84` | `OperatorAccessMatrixIntegrationTest` 5건 | 통과 |
| REQ-16 | `AdminSummaryService`, `findProgress`, `BatchJobName` | `AdminAccountingIntegrationTest`, `AdminBatchIntegrationTest` 10건, 화면 시험, e2e | 통과 |
| REQ-17 | `app/admin/(console)/accounting` | `admin-accounting.test.tsx`, `logs/screens.md`, e2e | 통과 |
| REQ-18 | `boot.sh:88` | `boot-test.sh:142-152`, `logs/boot-test.md` | 통과 |
| REQ-19 | `accounting-repair.sql`, `docs/runbook/accounting.md` | `GlRepairIntegrationTest` 11건, e2e의 복구 흐름 | 통과 |
| REQ-20 | `DailyClosingRepository.findMismatches` | `DailyClosingJobIntegrationTest`의 어긋남 17종과 원장 없는 이체, 다음 날 대변 | 통과 |
| REQ-21 | `closedPeriodsChanged`, `collectEntries`, `saveLateEntries` | `DailyClosingLateEntryIntegrationTest` 9건 | 통과 |

적용 제외 항목의 이유는 1회차와 같이 타당하다. 이번 변경으로 새로 적용할 영역은 없다.

#### 확인하지 못한 범위

- 시험, e2e, 성능 측정의 실제 실행과 snapshot 해시. 남은 기록으로만 판단했다.
- git diff와 작업 폴더의 미커밋 변경. 커밋 제목, 변경 통계, 현재 파일만 봤다.
- 고치기 전 코드에서 실행 계획 시험이 실패했다는 설명. 로그가 없어 확인할 수 없다. 이전 `perf.md`의 9회 기록과는 맞는다.
- 이전 버전 시험의 INSERT 문이 시작 커밋의 앱이 실제로 보내는 문장과 글자까지 같은지. 이전 서버를 띄워 확인하지 않았다는 점은 운영 절차에도 적혀 있다.
- 막힌 날의 새 안내 문구를 375폭에서 본 모습. `logs/screens.md`는 그 전의 화면 코드(`b3d36d1`) 기준이다. 짧은 글이라 위험은 낮다고 본다.
- REQ-01~04, 15, 18의 구현 본문은 이번에 다시 읽지 않았다. 1회차 확인, 변경 통계, 이번 시험 결과로 판단했다.
- 운영 자료에서의 마이그레이션 결과

### 2회차 개선의 처리

| 번호 | 처리 |
| --- | --- |
| 1, 2, 3 | 문서만 바뀐다. 완료한 뒤 별도 문서 커밋으로 고친다 |
| 4 | 다음 작업에서 대사도 인자 3개짜리 함수를 쓰게 바꾼다. 결과는 지금도 같다 |
| 5 | `logs/perf.md`에 커밋을 적었다 |
| 6 | 다음 작업에서 반복 횟수의 상한을 더한다. 전체 훑기는 지금도 잡힌다 |

## 요구사항별 검증

대상 snapshot: `d52e3aa85ae6335f29a62079075f71205df527ac73fc4207a205f1183361de23`. 시험 결과는 `evidence/verify-005`, e2e는 `logs/e2e.md`.

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `LedgerPosting`, `GlEntryRepository`, 입금·출금·만기 지급 | `GlEntryIntegrationTest` 9건 | 통과 |
| REQ-02 | `GlEntry`, `LedgerEntryImmutabilityGuard` | `GlEntryIntegrationTest`, `LedgerEntryImmutabilityGuardTest` 2건 | 통과 |
| REQ-03 | `ProductService`, `WithdrawalService`, `TransactionRepository.sumCashByAccount` | `CtrDetectionJobIntegrationTest` 9건, `ProductServiceIntegrationTest` 12건, `logs/ctr-subscription.md` | 통과 |
| REQ-04 | `TransactionHistoryService`, `transaction-history.tsx:30`, `labels.ts:62` | `TransactionHistoryServiceIntegrationTest` 14건, `history.test.tsx`, `admin-work.test.tsx:69` | 통과 |
| REQ-05 | V32:153-200 | `GlMigrationIntegrationTest` 4건 | 통과 |
| REQ-06 | `DailyClosingService`, `DailyClosingRepository.sumByAccount` | `DailyClosingJobIntegrationTest` 31건 | 통과 |
| REQ-07 | `DailyClosingService:61-94`, `DailyClosingTasklet:42-53` | `DailyClosingJobIntegrationTest`, `DailyClosingServiceTest` 4건 | 통과 |
| REQ-08 | `DailyClosingRepository.lock`, V32의 유일 인덱스 | `DailyClosingJobIntegrationTest`의 재실행과 동시 실행 | 통과 |
| REQ-09 | `DailyClosingTasklet:36-40`, `DailyClosingService:47-50` | `DailyClosingJobIntegrationTest`의 10분 경계, 오늘과 앞날, 앞선 날 | 통과 |
| REQ-10 | `sumByAccount`의 이체 미결제 | `DailyClosingJobIntegrationTest`의 자정을 넘긴 이체, 적용 전 이체 | 통과 |
| REQ-11 | `DailyClosingService:39` REPEATABLE READ, 잠금 범위 | `DailyClosingJobIntegrationTest.java:327-367` | 통과 |
| REQ-12 | `GeneralLedgerCheckRepository`, V33, 대사 상세 화면 | `GeneralLedgerCheckIntegrationTest` 7건, `LedgerReconciliationJobIntegrationTest` 13건, 화면 시험 | 통과 |
| REQ-13 | `AdminAccountingController`, `AdminAccountingRepository` | `AdminAccountingIntegrationTest` 7건, 화면 시험 | 통과 |
| REQ-14 | `AdminAccountingRepository.java:152-228` | `AdminAccountingIntegrationTest`, `AdminQueryPlanIntegrationTest` 2건, `perf.md:347` | 통과 |
| REQ-15 | `OperatorSecurityConfig:82-84` | `OperatorAccessMatrixIntegrationTest` 5건 | 통과 |
| REQ-16 | `AdminSummaryService`, `findProgress`, `BatchJobName` | `AdminAccountingIntegrationTest`, `AdminBatchIntegrationTest` 10건, 화면 시험, e2e | 통과 |
| REQ-17 | `app/admin/(console)/accounting` | `admin-accounting.test.tsx`, `logs/screens.md`, e2e | 통과 |
| REQ-18 | `boot.sh:88` | `boot-test.sh:142-152`, `logs/boot-test.md` | 통과 |
| REQ-19 | `accounting-repair.sql`, `docs/runbook/accounting.md` | `GlRepairIntegrationTest` 11건, e2e의 복구 흐름 | 통과 |
| REQ-20 | `DailyClosingRepository.findMismatches` | `DailyClosingJobIntegrationTest`의 어긋남 17종과 원장 없는 이체, 다음 날 대변 | 통과 |
| REQ-21 | `closedPeriodsChanged`, `collectEntries`, `saveLateEntries` | `DailyClosingLateEntryIntegrationTest` 9건 | 통과 |
