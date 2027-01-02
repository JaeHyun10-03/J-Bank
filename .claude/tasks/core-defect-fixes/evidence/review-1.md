# 검토 결과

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