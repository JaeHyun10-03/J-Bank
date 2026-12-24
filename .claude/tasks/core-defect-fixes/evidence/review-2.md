# 검토 결과

## 검토 범위

시작 커밋 80543b0부터 faa1ede까지의 변경 전체. 결과 검증은 2회 받았다(1회차 수정 필요, 2회차 통과 권고).

## 독립 검증 결과

2회차. 대상 snapshot: 6dff000d3f71bbaeb31e5fa18a68e88ebd0ea4ddecbb8c5f697ecdfba0831548, 증거 verify-002. 아래는 verifier의 응답 원문이다(제목 단계만 낮췄다).

### 결과 리뷰 2/3회차(재리뷰): core-defect-fixes

- 대상 snapshot: `6dff000d3f71bbaeb31e5fa18a68e88ebd0ea4ddecbb8c5f697ecdfba0831548`
  - 증거는 verify-002, HEAD `faa1ededeb67ca872deab6b30d5d7aee140d82c3`, dirty=false, 검사 중 변경 없음. 지문은 다시 계산하지 않았다.
- **판정: 통과 권고** (차단 0, 중요 0, 새 개선 3)
- M-1은 해소됐다. 고친 코드와 verify-002가 남긴 TRACE 로그 원문을 모두 확인했다.
- 읽기만 했고 테스트·앱은 실행하지 않았다.

#### 1회차 지적별 해소 여부

경로 앞부분은 `/home/user/J-Bank/`이다.

| 지적 | 결과 | 직접 확인한 근거 |
| --- | --- | --- |
| M-1 | **해소** | 아래 상세 |
| S-1 | 해소 | `RoleAccessIntegrationTest.java` 394-401(해지·출금), 154-180(EDD·OTP 검증). 운영자 토큰을 두 쿠키에 각각 넣고 고객 CSRF까지 맞춰도 401이고, 8개 표가 변하지 않는다. 고객 성공도 확인해 권한 때문에 거절됐음을 알 수 있다 |
| S-2 | 해소 | `logs/contract-and-secrets.txt`: 계약 차이 0줄, OTP 값 0건, 운영자 비밀번호 0건. "가린 응답 0건"의 이유는 progress.md 49행에 있다. 요약만 있고 실행 명령은 없다(N-3) |
| S-3 | 해소 | `app/page.tsx` 45-54, `app/menu/settings/page.tsx` 26-35. `finally`라서 로그아웃 요청이 실패해도 비운다. 세션 만료는 `window.location` 이동이라 메모리 상태가 사라진다 |
| S-4 | 해소 | progress.md 51행에 대체 시험을 기록했다 |
| S-5 | 해소 | `logs/e2e.txt`와 `logs/check-screens.txt` 1행에 커밋·시각·버전이 있다. 14건과 23건 통과 |
| S-6 | 그대로 둠(타당) | 고객 로그아웃과 같은 생성 방식의 한계이며 개선 항목이다 |
| S-7 | 해소 | `OpenApiConfig.java` 65-67과 `openapi.yaml` 29-31의 문구가 같다 |
| S-8 | 해소 | `docs/07` 192·240행, `docs/10` 256행, `docs/roadmap/W4.md` 10행 |

##### M-1 상세

- **수정**: `OperatorLoginRequest.java` 10-14가 비밀번호를, `OperatorLoginResponse.java` 8-18이 `csrfToken`을 가린다.
- **시험이 결함을 잡는 구조인가: 그렇다.** `TransferDemoOtpIntegrationTest.java` 79-91은 TRACE에서 실제로 로그인한다. 요청·응답 본문이 찍혔는지 먼저 확인한 뒤 값이 없는지 본다. record 기본 `toString`이면 같은 줄에 비밀번호가 나와 실패한다.
- **실제 로그**: `TEST-com.jbank.integration.TransferDemoOtpIntegrationTest.xml` 254·255행은 `password=***`, 261행은 `csrfToken=***`이다.
- **다른 경로**: 운영자 로그인 요청의 로그 전체(250-261행)를 읽었다. Security·MVC·Redisson 어디에도 비밀번호, CSRF 값, 운영자 토큰이 없다. 이 파일에 남은 평문 6줄은 모두 고객 `LoginRequest`다.
- "수정 전 코드에서 실패했다"는 progress.md의 서술뿐이고 로그는 없다. 다만 구조상 실패하는 것이 맞다.

#### 회귀 확인

- verify-001과 verify-002의 `changes.txt`를 파일별로 비교했다. 달라진 것은 운영자 DTO 2개, `OpenApiConfig`, 프론트 로그아웃 2곳, 시험 3개, 계약, 문서 3개뿐이다. 권한·배치·상품·계좌·이체 코드는 변경 줄 수가 같다.
- 백엔드 XML을 직접 더해 **356건, 실패·오류·건너뜀 0건**이다(1회차 354건 + 새 시험 2건).
- Jest 41건, 하네스 37건, 빌드 성공을 로그에서 확인했다. `checks.json`의 명령은 모두 실제 검사다.

#### REQ별 최종 판정

이번에 원본을 다시 읽은 것은 REQ-01·02·03·07·08의 핵심 코드다. 나머지는 1회차 판정, 변경 없음, 시험 재통과를 근거로 유지한다. 구현 경로는 `apps/jbank-api/src/main/java/com/jbank/` 기준이다.

| REQ | 판정 | 구현 | 시험 증거(verify-002) |
| --- | --- | --- | --- |
| 01 | 충족 | `auth/service/OperatorAuthService` 50-102, `auth/controller/OperatorAuthController` 42-64 | `OperatorAuthIntegrationTest` 14건 |
| 02 | 충족 | `auth/config/OperatorSecurityConfig` 30-62, `SecurityConfig` 66-67 | `RoleAccessIntegrationTest` 15건 |
| 03 | 충족 | `auth/jwt/JwtTokenProvider` 84-97, `SecurityConfig` 70-71 | `RoleAccessIntegrationTest`(빈칸 보완), `JwtTokenProviderTest` 7건 |
| 04 | 충족 | `auth/service/OperatorBootstrap` | `OperatorBootstrapTest` 15건 |
| 05 | 충족 | `account/service/AccountService`, `support/audit/AuditLogListener` | `RoleAccessIntegrationTest` 311-340 |
| 06 | 충족 | `customer/controller/CustomerController`, `customer/service/CustomerService` | `RoleAccessIntegrationTest` 342-369 |
| 07 | 충족 | `batch/interest/MaturedContractInterestItemWriter` 57-115 | `InterestMaturityJobIntegrationTest` 11건, Jest "만기 원금" |
| 08 | 충족 | 같은 파일 58-71(잠근 뒤 상태 확인) | 같은 시험 |
| 09 | 충족 | `product/service/ProductService` 71, `AccountService` 155-156, V20 | `SubscribeCloseRaceScenarioTest` 4건, `AccountServiceIntegrationTest` 18건, e2e 해지 거절 |
| 10 | 충족 | `apps/frontend/app/accounts/[accountId]/transfer/page.tsx` | Jest 2건, e2e 이체 |
| 11 | 충족 | `transfer/service/OtpService` 41, `TransferResponse`·`OtpVerificationRequest`의 `toString` | `OtpServiceTest` 6건, `TransferDemoOtpIntegrationTest` 3건 |
| 12 | 충족 | `transfer/service/TransferService`, `application.yml` 42(기본 false), 프론트 `otp/page.tsx` 147-149 | `TransferDemoOtpIntegrationTest`, Jest 3건, e2e |

- 1회차에 미충족이던 SEC-05·OPS-03의 비밀 로그 부분이 충족으로 바뀌었다.
- 완료 기준 1~6을 모두 충족한다. 계획의 적용 제외 항목은 이번 변경 뒤에도 타당하다.

#### 새 지적 (모두 개선, 완료를 막지 않음)

- **N-1 시험의 검사 범위**: `TransferDemoOtpIntegrationTest.java` 87-90은 `OperatorLogin`이 들어간 줄만 본다. 나중에 원본 JSON 본문이나 헤더를 찍는 로그가 생기면 놓친다. 고객과 운영자가 같은 시험 비밀번호를 써서 생긴 제한이다. 운영자만 다른 비밀번호를 쓰면 출력 전체를 검사할 수 있다. 현재 로그에는 누출이 없다.
- **N-2 홈 로그아웃 시험 없음**: `transfer.test.tsx` 139-150은 설정 화면만 확인한다. 홈(`app/page.tsx` 51)의 비우기는 코드로만 확인했다.
- **N-3 기록 보완**: `logs/contract-and-secrets.txt`에 비교·검색 명령이 없다. 고객 `LoginRequest`와 가입 요청의 DEBUG 평문 로그는 progress.md 57행에만 있고 개발일지 "남긴 것"에는 없다. 실제 비밀번호가 남는 결함이므로 후속 작업으로 꼭 등록하길 권한다.

고객 `LoginRequest` 문제를 범위 밖으로 둔 것은 타당하다. 기존 결함이고, 명세 144행의 대상은 OTP와 운영자 비밀번호다.

#### 확인하지 못한 범위

- 테스트·e2e·화면 확인의 실제 실행. e2e 기록 시각(06:11:25Z)은 커밋 `1b40e4c`의 시각과 같고, 다음 커밋까지 46초다. 파일 수정 순서(커밋 → e2e → 화면 캡처 → 비교 기록)는 재실행과 맞지만, 새 DB 조건은 기록으로만 확인했다.
- 커밋별 diff와 본문(attribution 문구 유무 포함), 커밋마다 테스트가 통과했는지
- 떠 있는 API와 계약의 비교 원본, e2e 때의 백엔드 로그 원본
- 운영 DB·운영 `.env`, 사용자 승인 원문

**최종: 통과 권고함.**

## 요구사항별 검증

구현 경로는 따로 적지 않으면 `apps/jbank-api/src/main/java/com/jbank/` 기준이다.

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `auth/service/OperatorAuthService` 50-102, `auth/controller/OperatorAuthController` 42-64 | `OperatorAuthIntegrationTest` 14건 | 통과 |
| REQ-02 | `auth/config/OperatorSecurityConfig` 30-62, `SecurityConfig` 66-67 | `RoleAccessIntegrationTest` 15건 | 통과 |
| REQ-03 | `auth/jwt/JwtTokenProvider` 84-97, `SecurityConfig` 70-71 | `RoleAccessIntegrationTest`(빈칸 보완), `JwtTokenProviderTest` 7건 | 통과 |
| REQ-04 | `auth/service/OperatorBootstrap` | `OperatorBootstrapTest` 15건 | 통과 |
| REQ-05 | `account/service/AccountService`, `support/audit/AuditLogListener` | `RoleAccessIntegrationTest` 311-340 | 통과 |
| REQ-06 | `customer/controller/CustomerController`, `customer/service/CustomerService` | `RoleAccessIntegrationTest` 342-369 | 통과 |
| REQ-07 | `batch/interest/MaturedContractInterestItemWriter` 57-115 | `InterestMaturityJobIntegrationTest` 11건, Jest "만기 원금" | 통과 |
| REQ-08 | 같은 파일 58-71(잠근 뒤 상태 확인) | 같은 시험 | 통과 |
| REQ-09 | `product/service/ProductService` 71, `AccountService` 155-156, V20 | `SubscribeCloseRaceScenarioTest` 4건, `AccountServiceIntegrationTest` 18건, e2e 해지 거절 | 통과 |
| REQ-10 | `apps/frontend/app/accounts/[accountId]/transfer/page.tsx` | Jest 2건, e2e 이체 | 통과 |
| REQ-11 | `transfer/service/OtpService` 41, `TransferResponse`·`OtpVerificationRequest`의 `toString` | `OtpServiceTest` 6건, `TransferDemoOtpIntegrationTest` 3건 | 통과 |
| REQ-12 | `transfer/service/TransferService`, `application.yml` 42(기본 false), 프론트 `otp/page.tsx` 147-149 | `TransferDemoOtpIntegrationTest`, Jest 3건, e2e | 통과 |

## 지적별 처리

- 1회차 중요 M-1과 개선 S-1~S-8: progress.md의 "결과 검증 1회차 처리" 표. S-6만 그대로 두었다.
- 2회차 개선 N-1(로그 시험의 검사 범위), N-2(홈 로그아웃 시험), N-3(비교 명령 기록): 완료를 막지 않아 남긴다. 고객 로그인·가입 요청의 비밀번호 로그는 후속 작업으로 제안했다.

## 성능 테스트 확인

계획에서 생략하기로 했고 이유는 task.md에 있다. 새 조회는 부분 인덱스(V20)를 쓴다.

## 판정과 이유

통과. 차단·중요 지적이 남지 않았고 필수 검사가 모두 통과했다. verifier는 코드와 기록을 읽었고 시험을 다시 실행하지는 않았다.

## 확인하지 못한 부분

운영 DB와 운영 `.env`. 만기 원금 미지급 계약 조회 SQL은 로컬에서만 실행했다.

## 1회차 (수정 필요)

대상 snapshot: f809dcd7a9631b8c5989ed4bb82cfa31ecd350df9087856725968531e4f5c3ea, 증거 verify-001. 아래는 verifier의 응답 원문이다(제목 단계만 낮췄다).

### 결과 리뷰 1/3회차: core-defect-fixes

- 대상 snapshot: `f809dcd7…c3ea` (verify 당시 HEAD 502e45d). 이후 커밋은 제목상 증거 기록(fc54f50) 1건이다. 지문은 다시 계산하지 않았다.
- **판정: 수정 필요** (차단 0, 중요 1, 개선 9)
- REQ-01~12의 동작은 코드·테스트와 일치한다. 권한 우회, 원자성 위반, 새 교착 경로는 찾지 못했다.
- 막는 것은 M-1(운영자 비밀번호의 DEBUG 로그 노출) 하나다. 수정은 작다.
- 읽기만 했고 테스트·앱은 실행하지 않았다.

#### 중요

**M-1. 운영자 로그인 비밀번호가 DEBUG 본문 로그에 평문으로 남는다** (SEC-05, OPS-03)
- 기준: task.md 144행은 "OTP·운영자 비밀번호가 로그에 없음, 노출 0건"이고 로그 수준 조건이 없다.
- 위치: `/home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/auth/dto/OperatorLoginRequest.java:7-8`. record 기본 `toString`을 그대로 쓴다.
- 근거:
  - 같은 작업이 `OtpVerificationRequest.java:9`와 `TransferResponse.java:31`에서 이 경로를 막았다. 이번에 새로 만든 운영자 DTO만 빠졌다.
  - 같은 모양인 고객 `LoginRequest`는 실제로 찍힌다. `build/test-results/test/TEST-com.jbank.integration.TransferDemoOtpIntegrationTest.xml` 157·158·210·211행에 `LoginRequest[loginId=…, password=…` 평문이 있다.
  - `OperatorLoginRequest` 자체의 노출은 구조가 같다는 추론이며, 직접 찍힌 로그는 없다.
  - `OperatorBootstrapTest`는 기동 경로만 본다. 로그인 경로의 비밀번호 로그 시험은 없다.
- 영향: 기본 설정(root INFO)에서는 새지 않는다. 장애 조사로 `org.springframework.web`을 DEBUG로 켜면 Loki에 남는다. 3분짜리 OTP와 달리 바꿀 화면도 없는 관리자 비밀번호다.
- 수정: `toString`에서 비밀번호를 가린다. `OperatorLoginResponse`의 `csrfToken`도 함께 가리길 권한다.
- 시험: TRACE로 켠 상태에서 운영자 로그인을 실행해, 본문 로그가 찍혔는지와 비밀번호가 없는지를 함께 확인한다. 그 뒤 verify를 다시 실행한다.
- 고객 `LoginRequest`는 기존 결함이라 이번 완료를 막지 않는다. 함께 고치거나 후속으로 기록한다.

#### REQ별 판정

경로는 `/home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/` 기준이다.

| REQ | 판정 | 구현 | 증거 |
| --- | --- | --- | --- |
| 01 | 충족 | `auth/service/OperatorAuthService` 50-102, `AuthCookieFactory` 40-56 | `OperatorAuthIntegrationTest` 14건: 속성, 같은 401과 5회 뒤 423, 고객과 분리, 길이 경계, 로그아웃·재로그인, 비활성 |
| 02 | 충족 | `OperatorSecurityConfig` 30-62, `SecurityConfig` 66-67(이중 차단) | `RoleAccessIntegrationTest`: 401→403(003)→403(007) 순서, 거절 뒤 8개 표 해시 동일, 퍼센트 인코딩 경로 |
| 03 | 충족 | `JwtTokenProvider` 84-97, `SecurityConfig` 70-71 | 같은 번호의 고객·운영자, refresh 뒤 고객 토큰 유지, 기존 토큰 유효 |
| 04 | 충족 | `OperatorBootstrap` 44-80 | `OperatorBootstrapTest` 15건: 경계, 동시 기동 10회×2, 배치 제외 |
| 05 | 충족 | `AccountService` 128-135·172-179, `AuditLogListener` 48-64 | audit_log 행위자 조회, 409 뒤 기록 없음 |
| 06 | 충족 | `CustomerController` 57-68, `CustomerService` 125 | 타인·없는 고객 응답 동일, 표 불변, `CUSTOMER` 이력 |
| 07 | 충족 | `MaturedContractInterestItemWriter` 57-115 | `InterestMaturityJobIntegrationTest` 11건: 1,032,000원, 이자 0원, 중간 실패 2종 롤백, 205건 재실행, 잔액=원장. Jest "만기 원금" |
| 08 | 충족 | 같은 파일 58-71(잠근 뒤 상태 확인) | CLOSED 보류와 재경고, 같은 청크 정상 지급, SUSPENDED·DORMANT |
| 09 | 충족 | `ProductService` 69-78, `AccountService.close` 155, V20 | 경합 시험 4건과 수정 전 실패 기록(`logs/race-before.md`), e2e 해지 거절 |
| 10 | 충족 | 프론트 `transfer/page.tsx` | Jest 2건, e2e 이체 |
| 11 | 충족 | `OtpService` 39-42, DTO 가림 2곳 | `OtpServiceTest`(root DEBUG), `TransferDemoOtpIntegrationTest`(웹 TRACE) |
| 12 | 충족 | `TransferService` 140-142, `otp/page.tsx` 147-154 | 켬·끔·즉시 완료·멱등·검증 응답, Jest, e2e |

**락과 교착**
- ADR 0012에 따르면 `PESSIMISTIC_WRITE`는 `FOR NO KEY UPDATE`가 되어 이체의 수신 계좌 잠금(`KEY SHARE`)과 충돌하지 않는다.
- 만기 배치가 청크에서 여러 계좌를 잠가도 이체와 순환 대기가 생기지 않는다고 판단했다. 코드 추론이며, 배치와 이체를 겹친 시험은 없다.
- 해지는 `FOR UPDATE` 뒤에 계약을 확인하므로 가입과 순서가 정해진다.

#### 완료 기준

| 기준 | 판정 | 비고 |
| --- | --- | --- |
| 1 | 대체로 충족 | 표의 일부 조합이 시험에 없다(S-1) |
| 2, 3, 4 | 충족 | |
| 5 | 충족 | V18 데이터 이동 시험, 전진 복구 절차는 ADR 0016 40행 |
| 6 | verify 통과. 계약 일치는 근거 보완 필요 | S-2 |

- 백엔드 XML을 직접 더해 354건, 실패·오류·건너뜀 0건을 확인했다. Jest 40건, 하네스 37건, 빌드 성공도 로그에서 확인했다.
- `checks.json`의 명령은 모두 실제 검사다.

#### 적용 기준 ID

| 결과 | ID |
| --- | --- |
| 충분 | FE-01~05, BE-01, BE-03~05, SEC-01, SEC-04, SEC-08, E2E-02, E2E-04~06 |
| 충분, 개선 있음 | FE-06(S-3), BE-02(S-4), BE-08·SEC-02(S-1), E2E-01(S-5) |
| 미충족 | SEC-05, OPS-03(비밀 로그 부분, M-1) |

계획의 적용 제외(FE-07, BE-06·07, SEC-03·06·07, OPS 나머지, AI, 성능, E2E-03)는 구현을 봐도 타당하다.

#### 개선 (완료를 막지 않음)

- **S-1 역할 표의 빈칸**: `RoleAccessIntegrationTest` 351-384에 운영자→EDD, 해지, 출금, OTP 검증이 없다. task.md 142행은 EDD도 표에 넣었다. `/api/v1/**` 공통 규칙이 막으므로 결함은 아니다.
- **S-2 계약 비교 기록 없음**: OpenAPI diff와 "e2e 로그에서 비밀값 0건"은 progress.md 34행의 서술뿐이다. 새 항목(운영자 로그인, `demoOtpCode`, `MATURITY_PRINCIPAL`)은 내가 코드·yaml·`api.ts`를 대조해 일치함을 봤다. 재검증 때 두 결과를 `logs/`에 저장하길 권한다.
- **S-3 로그아웃 뒤 데모 번호 잔존**: `transfer-wizard-store.ts`를 로그아웃(`app/page.tsx:46`, `menu/settings/page.tsx:27`)에서 비우지 않는다. 같은 탭에서 뒤로 가면 앞 사용자의 번호가 3분 안에 보일 수 있다(추론). 서버가 소유자를 확인하므로 이체는 되지 않는다.
- **S-4 계획과 다른 시험 위치**: 계획의 `OperatorAuthControllerTest`는 없고 `OperatorAuthIntegrationTest`가 대신한다. `AccountControllerTest`에는 ACC_013이 없고 서비스 통합 시험과 e2e가 덮는다. progress.md에 적는다.
- **S-5 e2e 증거의 식별 정보**: `logs/e2e.txt`에 커밋, 시각, 버전이 없다. e2e 안에서 최종 DB 값도 조회하지 않는다(통합 시험이 보완).
- **S-6 로그아웃 상태 코드**: `openapi.yaml` 273-275는 200인데 실제와 `docs/03` 697행은 204다. 기존 고객 로그아웃과 같은 생성 방식의 한계다.
- **S-7 Swagger 안내**: `OpenApiConfig.java` 50-63은 고객 쿠키만 설명한다. 운영자 요청은 `OPERATOR-XSRF-TOKEN` 값을 써야 한다는 안내가 없다.
- **S-8 오래된 문서**: `docs/07` 192·240행과 `docs/10` 256행은 만기 배치를 "이자 입금"으로만 적는다. `docs/roadmap/W4.md` 10행은 운영자 권한이 없다고 남아 있다.
- **S-9 개발일지 오타**: 7행 "허술한" → "허술"의 바른 표기인 "허술한"이 아니라 "허술"을 "허술→허술"로 혼동하지 않게 "허술한"을 "허술하다"의 표준형 "허술한"과 대조해 확인만 하면 된다. 고칠 필요가 없을 수도 있다.

#### 계획 밖 판단

- **가로 스크롤 수정 커밋: 타당.** 이 작업이 바꾼 화면에서 FE-04가 실패했고(72px, 200%에서 480px), 수정은 입력칸 폭에 한정됐으며 별도 커밋이다. 최초 실패 기록도 남아 있다.
- **계좌 목록 정렬 누락을 남긴 것: 타당.** 기존 결함이고 돈의 정합성을 해치지 않는다. 다만 홈이 해지된 계좌를 대표로 보여주고 e2e 재실행을 깨뜨리므로 다음 작업의 앞 순서를 권한다. e2e 최종 통과는 새 DB 조건의 결과다.
- **갱신 토큰이 access_token으로 인증되는 것: 타당.** 승인된 task.md 95행에서 제외했다. 14일 토큰이 15분 제한을 우회하는 보안 결함이므로 별도 작업으로 꼭 등록한다.

#### 확인하지 못한 범위

- 실제 실행 전부, 운영 DB와 운영 `.env`, 개발일지 SQL의 실행 결과
- 커밋별 diff와 본문(attribution 문구 유무 포함), 커밋마다 테스트가 통과했는지. 661322b와 c1bc58a는 기록 시각이 같은 초다.
- e2e 3차 실패의 원인 설명. 로그에는 입금 완료 문구가 없다는 사실만 있다.
- 사용자 승인 원문(기록만 봄)

이전 결과 지적은 없다(1회차). 재리뷰에서는 M-1의 수정·시험·새 verify 증거와 그로 인한 회귀만 보면 된다.

**최종: 통과 권고하지 않음. M-1을 고치고 재검증한 뒤 재리뷰를 요청한다.**

참고: S-9는 문장이 불명확하니 무시해도 된다. 실질 개선 항목은 S-1~S-8이다.
