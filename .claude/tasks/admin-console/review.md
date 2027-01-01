# 검토 기록

## 검토 범위

작업 시작 커밋 `9c0f718` 이후의 변경 전체. 요구사항 REQ-01~18, 적용 기준은 `task.md`의 표와 같다.

## 독립 검증 결과

### 1회차: 수정 필요

대상 snapshot: `888c3d58d6adefae901007b60ffb46b4d09fc42b30e08af28d843416b5775886` (verify-001). verifier의 실제 응답이다(저장소 절대 경로만 상대 경로로 바꿨다).

#### 결과 리뷰 1/3회차: admin-console

- 모드: 결과 리뷰
- 검증 대상 snapshot: `888c3d58d6adefae901007b60ffb46b4d09fc42b30e08af28d843416b5775886` (HEAD 13030cf, dirty=false, 검사 중 변경 없음)
- **판정: 수정 필요** (차단 0, 중요 1, 개선 6)

중요 1건은 운영자 추가에서 아이디가 중복될 때 화면이 이유를 알리지 않는 것이다(REQ-17). 수정 범위는 작다. 요청받은 백엔드 항목(권한 우회, 가림, 잠금·경합, 감사 원자성, 커서, 되돌리기 SQL)에서는 차단·중요 결함을 찾지 못했다.

나는 파일을 읽기만 했다. 테스트·명령은 실행하지 않았고, 실행 사실은 로그와 결과 XML로만 확인했다.

##### 지적

###### R1-1 [중요] FE-02, FE-03, E2E-04 / REQ-17: 운영자 추가의 409(중복 아이디)에서 이유 대신 틀린 안내가 나온다

- 위치
  - `apps/frontend/lib/admin/errors.ts:4-19`(문구 표), `:27-30`(기본 문구)
  - `apps/frontend/app/admin/(console)/operators/page.tsx:143-147, 180`
  - `apps/jbank-api/src/main/java/com/jbank/auth/service/OperatorManagementService.java:68`
- 근거
  - 서버는 중복 아이디에 409 `ACC_011_DUPLICATE_LOGIN_ID`를 준다. 백엔드 시험과 `docs/03` 885행도 같다.
  - 어드민 문구 표에 이 코드가 없어 조회 실패용 기본 문구 "불러오지 못했어요. 잠시 후 다시 시도해주세요."가 나온다.
  - 어드민 서비스·운영자 인증·계좌 상태 변경이 던지는 코드를 표와 대조했다. 화면에서 실제로 만날 수 있는데 빠진 코드는 이것뿐이다.
- 재현: 관리자 → 운영자 추가 → 이미 있는 아이디 입력 → 추가하기.
- 영향
  - REQ-17의 "409면 이유를 알리고"에 어긋난다. 다시 시도해도 계속 실패하는데 재시도를 권한다.
  - 추가 요청의 응답이 끊긴 뒤 다시 누르면 이미 만들어졌다는 사실을 창의 문구로 알 수 없다.
  - 데이터 손상은 없다.
- 필요한 수정: 문구 표에 `ACC_011`을 넣는다(예: "이미 있는 아이디예요."). 상태 변경 요청의 기본 문구도 조회용("불러오지 못했어요")과 나누는 편이 좋다.
- 필요한 시험: `__tests__/admin-shell.test.tsx`에서 `post /admin/operators`가 409 `ACC_011`일 때 창 안에 중복 안내가 보이고 목록을 다시 받는지 확인한다. 지금 시험에는 이 경우가 없다.

###### 개선 (완료를 막지 않음)

| # | 기준 | 위치 | 내용 | 제안 |
| --- | --- | --- | --- | --- |
| R1-2 | 문서 | `docs/03_J-Bank_API설계.md:933` | "이벤트 종류는 ADR 0019에 있다"고 하지만 ADR 0019에는 이벤트 목록이 없다. 전체 표는 task.md에만 있다 | 표를 ADR이나 `docs/03`에 옮기거나 문장을 고친다 |
| R1-3 | SEC-02 | `OperatorAccessMatrixIntegrationTest.java:208-218` | 거절 뒤 DB 비교 대상에 `account_release_requests`가 없어 "바꿀 수 있는 모든 표"라는 주석과 다르다. 경로 번호가 0이라 거절이 안 돼도 DB 변화로는 드러나지 않을 수 있다. 403 단언은 있다 | 표를 추가하고 실제 행의 번호로 호출한다 |
| R1-4 | BE-02 | `AuditLogService.java:43-50` | `from`이 미래이고 `to`를 생략하면 시작이 끝보다 늦은데 400이 아니라 빈 목록이다. 화면은 늘 둘 다 보내 만나지 않는다 | 기본값을 채운 뒤 순서를 검사하고 경계 시험 1건을 더한다 |
| R1-5 | FE-02 | `operators/page.tsx:219-232` | 역할 변경 창은 지금 역할이 골라진 채 보낼 수 있다. 그대로 보내면 409이고 "그사이 다른 운영자가 처리했거나…"로 나와 사실과 다르다 | 역할이 같으면 버튼을 끈다 |
| R1-6 | OPS-05 | `docs/runbook/admin.md`, `admin-rollback.sql` | 되돌리기 SQL이 닫은 해제 요청과 중지한 계정은 감사로그에 남지 않는데 절차서에 언급이 없다 | 한 줄로 적는다 |
| R1-7 | 문서 | `docs/adr/0016-operator-account.md:27` | "운영자가 한 명이라도 있으면 아무것도 하지 않는다"가 지금 구현(체험 계정 제외)과 다르다. ADR 0019에도 이 변경이 없다 | ADR 0019에 한 줄 더한다 |

미검증 추정(지적으로 세지 않음): 검색어·사유에 NUL 문자를 넣으면 500이 날 가능성, 이름 LIKE 조회가 generic plan으로 바뀌면 인덱스를 못 쓸 가능성.

##### 직접 확인한 항목

- **권한 우회**: 못 찾음. 경로 허용표와 `denyAll`이 있고 고객 체인도 같은 경로를 막는다. 역할은 요청마다 DB에서 읽는다.
- **체험 응답**: 원문이 새는 필드를 못 찾음. 필드별로 명시해 만들고 감사로그의 상세·요청 번호는 비운다. 검색어와 행위자·대상 지정은 403이다.
- **해제 승인**: 계좌 → 요청 순으로 잠근다. 상태 변경과 고객 해지도 같다. DB에 부분 유니크 인덱스와 승인자≠요청자 CHECK가 있다.
- **409와 취소·닫기**: 요청 닫기는 커밋한 뒤 409를 던진다. 인증 대기 이체는 완료 트랜잭션이 되돌려진 뒤 별도 트랜잭션에서 취소한다. 둘 다 409 때문에 되돌려지지 않는다.
- **정지×인증 완료**: 두 잠금이 충돌해 차례로 처리된다. 시험이 실제 락 대기를 만든다.
- **감사 기록**: 같은 트랜잭션에서 저장한다. 시험이 DB 트리거로 저장 실패를 강제한다. 금지 값은 찾지 못했다.
- **커서**: 시각+번호 또는 번호 기준이라 누락·중복 경로를 못 찾음.
- **되돌리기**: SQL과 runbook 절차가 일치한다.
- **프론트**
  - 이중 클릭은 ref로 막고, 성공·실패 모두 다시 조회한다.
  - 끊긴 응답은 "처리됐는지 알 수 없어요"로 안내한다.
  - 캐시는 운영자 번호를 key로 통째로 새로 만든다.
  - 복귀 주소는 URL로 해석한 뒤 origin과 경로를 검사한다.
  - 409 처리는 R1-1 외에 이상 없음.
- **고객 인증 화면**: `ACC_009`·`TXN_004`는 아직 완료되지 않은 거래에만 오므로 취소 안내가 맞다. 취소 응답이 끊긴 뒤의 `TXN_005`는 단정하지 않고 거래내역으로 보낸다.

##### REQ별 판정

증거는 따로 적지 않으면 verify-001의 check-5(백엔드) 또는 check-4(화면)다. 시험 이름의 `IntegrationTest`는 생략했다.

| REQ | 구현 위치 | 시험·추가 증거 | 판정 |
| --- | --- | --- | --- |
| 01 | `OperatorSecurityConfig`, `OperatorAuthenticationFilter` | OperatorAccessMatrix, RoleAccess | 충족 (R1-3) |
| 02 | `OperatorManagementService`, `OperatorPasswordPolicy`, `OperatorBootstrap` | OperatorManagement, OperatorBootstrap | 서버 충족, 화면 안내는 R1-1 |
| 03 | `OperatorManagementService` (advisory lock) | OperatorManagement | 충족 |
| 04 | `OperatorAuthService` | OperatorManagement | 충족 |
| 05 | `DemoOperatorService`, DemoRequestLimit | DemoOperator, DemoOperatorDisabled | 충족 |
| 06 | `DemoView`, `AdminCustomerService`, `AdminAuditLogService` | DemoOperator, e2e | 충족 |
| 07 | `AdminCustomerService`, `AdminCustomerRepository` | AdminCustomer | 충족 |
| 08 | `AdminCustomerService`, `TransactionRepository` | AdminCustomer | 충족 |
| 09 | `AccountService`, `TransferService`, `OtpVerificationService` | SuspendPendingTransfer, AccountRelease, e2e | 충족 |
| 10 | `AdminAccountReleaseService`, V27 | AccountRelease, e2e | 충족 |
| 11 | `AdminAccountReleaseService`, `PendingReleaseCloser` | AccountRelease (LockWaits) | 충족 |
| 12 | `AdminSuspiciousTransactionService`, V28 | SuspiciousTransactionCase, e2e | 충족 |
| 13 | `AuditLogListener`, `LoginAuditor`, `PersonalDataAccess` | AuditTrail | 충족 |
| 14 | `LoginAuditor`, `LoginAttemptService` | AuditTrail | 충족 |
| 15 | `Cursor*`, `KeysetPredicates`, `AuditLogService` | AdminAuditLog, AdminQueryPlan, `logs/query-plan.md` | 충족, 경계 1건 R1-4 |
| 16 | `middleware.ts`, `next-path.ts`, `admin-shell.tsx`, `operator.tsx` | admin-access, admin-shell, e2e | 충족 |
| 17 | `app/admin/(console)/**`, `components/admin/**`, OTP 화면 | admin-work, admin-shell, transfer, `logs/screens.md`, e2e | **미충족: R1-1** |
| 18 | V23~V29, runbook, rollback SQL | AdminMigration, `logs/rollback.md` | 충족 (이전 버전 실제 기동은 계획대로 안 함) |

완료 기준 2의 참고: 92일+드문 종류 조건의 감사로그 조회는 약 7.5만 줄(30만의 25%)을 읽는다. 표 전체 훑기는 아니어서 충족으로 보았고, `query-plan.md`에도 적혀 있다.

##### 기준 ID별 판정

| 기준 | 판정 |
| --- | --- |
| FE-01 | 통과. lint·tsc·build exit 0 |
| FE-02, FE-03 | **수정 필요** (R1-1) |
| FE-04, FE-05 | 로그 기준 통과. 스크린샷은 저장소에 없어 `screens.md` 수치로만 확인 |
| FE-06 | 통과 |
| BE-01, BE-03, BE-04, BE-05, BE-08 | 통과 |
| BE-02 | 통과 (개선 R1-4) |
| OPS-03, OPS-05 | 통과 (개선 R1-6) |
| SEC-01~05, SEC-08 | 통과 (SEC-02 개선 R1-3) |
| E2E-01~03, E2E-05, E2E-06 | 로그 기준 통과. 31건 2회, 건너뜀 0, 최초 실패 1건의 원인과 처리도 기록됨 |
| E2E-04 | **R1-1 수정 뒤 재확인** |

##### 적용 제외의 타당성

모두 타당하다.

- FE-07: 합의한 성능 예산이 없다.
- BE-06: 외부 호출이 없다.
- BE-07: 새 비동기·캐시가 없다.
- SEC-06: 새 의존성·이미지가 없다.
- SEC-07: 자격증명과 전송 방식이 그대로다.
- 나머지 OPS: 빌드·CI·기동 방식이 그대로다.
- AI: 해당 기능이 없다.
- 부하 시험: 제외 이유가 적혀 있고, 감사 인덱스 증가의 영향을 재지 않은 것도 `docs/11` 27번에 한계로 적었다.

##### 읽은 자료

- 작업 자료: task.md, progress.md, testing-policy, 상세 기준 5종(frontend, backend, security, devops, e2e), `.claude/checks.json`(실제 앱 검사 명령임을 확인), evidence의 checks.json·changes.txt·check-4~6.log, 백엔드 결과 XML, logs 5종
- 코드: 백엔드 주요 코드와 어드민 관련 시험, V23~V29, 어드민 프론트 코드와 시험, `e2e/admin.spec.ts`
- 문서: runbook과 SQL 2종, ADR 0016·0019, 개발일지, `docs/11`. `docs/01`·`02`·`03`·`04`·`05`·`10`은 어드민 관련 부분만 읽음

##### 확인하지 못한 범위

- 테스트·빌드·e2e·화면 측정·되돌리기 SQL의 실행 자체. 기록으로만 확인했다.
- e2e와 화면 측정은 verify 묶음 밖에서 따로 돌린 기록이다. 로그는 앱 코드가 `8e217a9`와 같다고 적었고, 최종 HEAD와의 git 차이는 직접 비교하지 못했다.
- 생성한 OpenAPI와 커밋본의 일치는 `logs/openapi-check.md`로만 확인했다.
- `transfer.test.tsx`는 계좌 정지·끊긴 응답 관련 줄만 검색해 확인했다.

##### 이전 지적

결과 리뷰로는 처음이라 해당 없음.

##### 다음 회차에서 볼 것

R1-1의 수정과 시험, 새 snapshot의 verify 결과. 수정은 운영자 추가 화면의 문구에 한정되므로 e2e는 영향 범위를 근거로 판단하면 된다.

### 1회차 처리

증거 폴더의 `review-1.md`는 1회차 실패를 등록할 때의 사본이다. 그때 이 파일에 응답 본문을 잘못 옮겨 두어 사본에는 본문이 없다. 위의 본문이 verifier의 실제 응답이다.

| 지적 | 처리 |
| --- | --- |
| R1-1 중요 | `lib/admin/errors.ts`에 중복 아이디 문구를 넣고, 바꾸는 요청의 기본 문구를 조회용과 나눴다. 창 안의 안내와 목록 재조회를 `admin-shell.test.tsx`가 확인한다 |
| R1-2 | ADR 0019에 감사 이벤트 표를 넣었다 |
| R1-3 | 비교하는 표에 해제 요청을 더하고, 권한만 있으면 성공할 실제 행과 본문으로 거절을 확인한다. 그 요청이 관리자에게는 실제로 DB를 바꾸는지도 따로 확인한다. 대상이 본인인 비밀번호 변경·로그아웃과 순서가 있는 취소·결론은 그 확인에서 뺐다 |
| R1-4 | 기본값을 채운 뒤 순서를 비교한다. 시작만 미래인 요청이 400인 시험을 더했다 |
| R1-5 | 역할이 그대로면 버튼을 끈다. 시험을 더했다 |
| R1-6 | 절차서에 적었다 |
| R1-7 | ADR 0019에 적었다 |
