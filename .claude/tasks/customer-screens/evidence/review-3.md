# 검토 기록

## 검토 범위

작업 시작 커밋 `a102858` 이후 이번 작업의 변경 전체. 요구사항 REQ-01~21, 적용 기준은 `task.md`의 표와 같다.

## 독립 검증 결과

최종 대상 snapshot: `0907b8a4682a9570c95b8966cce49caa518053e83337f25481f559977d2740f8` (verify-006). 3회차가 이 snapshot을 검토했다.

### 1회차: 수정 필요

verifier의 실제 응답이다(저장소 절대 경로만 상대 경로로 바꿨다).

#### 결과 리뷰 1/3회차: customer-screens

- 모드: 결과 리뷰(최초)
- 대상 snapshot: `b940ba92395d29d0af4da39d063bcdc41ed313d38c1b498bdfc867c440038f89` (HEAD `c6d24cc`, 시작 커밋 `a102858`, evidence는 verify-002)
- 파일을 읽기만 했다. 명령, 테스트, 재현은 실행하지 않았다. 아래 결함은 코드 경로로 판단했다.
- **판정: 수정 필요** (차단 2, 중요 3, 개선 8, 필수 e2e 미실행 1)

백엔드의 돈·동시성·인증 횟수 제한에서는 결함을 찾지 못했다. 막는 문제는 모두 **응답이 끊긴 뒤의 화면 처리**와 **명세에 적은 시험의 누락**이다.

줄여 쓴 경로의 기준:
- `FE/` = `apps/frontend/`
- `BE/` = `apps/jbank-api/src/main/java/com/jbank/`
- `BT/` = `apps/jbank-api/src/test/java/com/jbank/`
- `docs/` = `docs/`

##### 1. 막는 지적

###### F-1 [차단] 고액 이체가 완료됐는데 "돈은 빠져나가지 않았어요"라고 안내한다
- 기준: FE-03, E2E-03·04, REQ-09
- 위치: `FE/app/accounts/[accountId]/transfer/otp/page.tsx` 21-22, 60-63, 95행. `FE/components/otp-form.tsx` 58행
- 재현 순서
  1. 인증 확인이 서버에서 성공했지만 응답이 끊긴다.
  2. 62행의 문구가 "다시 눌러도 같은 거래는 한 번만 처리됩니다"라며 재시도를 권한다.
  3. 다시 누르면 거래가 이미 COMPLETED라 409 TXN_005가 온다(`BE/transfer/service/OtpVerificationService.java` 47-48행).
  4. 화면은 "이체가 취소됐어요. 돈은 빠져나가지 않았어요. 이체를 다시 시도해주세요"라고 한다.
- 재시도하지 않고 3분이 지나도 `over`가 되어 같은 문구가 나온다.
- 첫 확인이 아직 처리 중일 때 재시도하면, 번호가 이미 소비돼 410 AUTH_005가 올 수 있다. 결과는 같다.
- 영향: 1천만 원을 넘는 이체를 고객이 두 번 보낼 수 있다.
- TXN_005는 "이미 완료 **또는** 취소"다(`docs/03_J-Bank_API설계.md` 316행). `docs/04_J-Bank_화면플로우차트.md` 220행도 "이미 처리되었거나 취소된 거래 안내 → AccountDetail"이라 화면이 문서와 다르다.
- 수정
  - TXN_005이거나, 결과를 모르는 채 만료되면 취소·미출금이라고 단정하지 않는다.
  - 거래내역으로 실제 상태를 확인하게 하고, 재송금 버튼을 바로 주지 않는다.
- 시험(Jest)
  - `networkError` → 재시도 409에서 "취소됐어요", "빠져나가지 않았어요"가 없다.
  - `networkError` 뒤 타이머가 만료돼도 같다.

###### F-2 [차단] 이미 시작된 고액 예약을 "등록되지 않았어요"라고 하고 새 키로 다시 등록시킨다
- 기준: FE-03, E2E-03, REQ-15·21
- 위치: `FE/app/scheduled-transfers/new/page.tsx` 50-51, 132-145, 272-280행
- 근거
  - 인증 확인이 성공해 ACTIVE가 됐는데 응답이 끊기면 재시도는 409 TXN_005다. `ScheduledTransferApiIntegrationTest` 202행이 이 응답을 확인한다.
  - 화면은 `DISCARDED_CODES`로 처리하고, "다시 등록하기"가 `attempt`를 늘려 **새 멱등키**를 만든다.
  - 응답이 끊긴 뒤 타이머가 만료돼도 같다.
- 영향: 1천만 원을 넘는 예약이 두 건 활성화된다. 매달 반복이면 매달 두 번 나간다.
- `FE/__tests__/scheduled-transfer.test.tsx` 130-147행은 TXN_005면 무조건 재등록하는 동작을 정답으로 고정한다.
- REQ-15의 재등록 안내는 **만료된** 예약에 대한 것이다. 시작된 예약의 409와 구분해야 한다.
- 수정
  - `GET /scheduled-transfers/{id}`로 상태를 확인한다. ACTIVE나 COMPLETED면 등록 완료, CANCELLED일 때만 재등록을 안내한다. 조회도 실패하면 예약 목록을 확인하게 한다.
  - `docs/04` 291행을 함께 고친다.
  - 143행은 응답이 없을 때도 "요청을 처리하지 못했습니다"라고 단정한다. 결과를 모른다는 문구로 바꾼다.
- 시험: 끊김 → 409 → 상세 ACTIVE면 완료이고 등록 요청은 1건. 상세 CANCELLED면 새 키.

###### F-3 [중요] 취소된 거래·예약을 완료로 보여준다
- 기준: FE-03, E2E-04, REQ-09·21("인증을 마치지 않으면 등록된 것처럼 보이지 않는다")
- 위치
  - 예약: `FE/app/scheduled-transfers/new/page.tsx` 90-104행. PENDING_OTP가 아니면 모두 `done`이다.
  - 송금: `FE/app/accounts/[accountId]/transfer/confirm/page.tsx` 61-80행. PENDING_OTP가 아니면 모두 완료 카드다.
- 재현 순서: 고액 요청의 응답이 끊긴다 → 3분이 지나 서버가 취소한다 → 같은 키로 다시 누른다 → 서버가 CANCELLED인 처음 결과를 돌려준다 → 화면은 "등록했어요" 또는 "보냈어요"라고 한다.
  - 서버 근거: `BE/scheduled/service/ScheduledTransferService.java` 83-87행, `BE/transfer/service/TransferService.java` 77-79행
  - `docs/04` 296행도 "같은 키를 쓰면 이미 취소된 처음 예약이 돌아온다"고 적었다.
- 영향: 보내지 않은 돈을 보냈다고 믿는다.
- 수정: 송금은 COMPLETED, 예약은 ACTIVE(재요청이면 COMPLETED 포함)일 때만 완료로 본다. CANCELLED면 취소됐다고 알리고 새 키로 다시 시작하게 한다.
- 시험: 두 화면에서 끊김 → 재요청 CANCELLED면 완료 문구가 없다.

###### F-4 [중요] 끊긴 송금에서 뒤로 갔다 오면 같은 내용도 새 멱등키로 나간다
- 기준: E2E-03(응답 유실·뒤로 가기)
- 위치: `FE/lib/money-request.ts` 9-18행, `transfer/confirm/page.tsx` 43행과 102-106행
- 근거
  - 키가 컴포넌트의 `useRef`에만 있다. 응답이 끊긴 뒤 뒤로 가서 다시 "다음 → 보내기"를 누르면 내용이 같아도 새 키다.
  - 주석에 의도라고 적혀 있지만, `docs/03` 72행("보낼 내용이 그대로면 키를 유지")과 `docs/04` 232행("같은 내용으로 다시 누르면 … 두 번 나가지 않는다")은 이 경로에서 틀린다.
  - `docs/11`의 한계 15~21번에도 없다.
- 영향: 첫 이체가 처리됐다면 중복 이체다.
- 수정: 결과를 모르는 요청의 키를 스토어에 두고, 성공이나 확정된 실패 전까지 같은 내용이면 다시 쓴다. 또는 결과를 모르는 상태에서 뒤로 가면 거래내역을 먼저 확인하게 한다. 입출금과 가져오기도 같은 방식인지 함께 본다.
- 한계로 남기려면 메인이 정하지 말고 사용자가 선택해야 한다.
- 시험: 끊김 → 화면을 다시 띄움 → 같은 키, 또는 확인 안내.

###### F-5 [중요] 명세에 적은 필수 시험·증거가 빠졌다

| 명세 | 빠진 것 | 근거 |
| --- | --- | --- |
| REQ-15, BE-02 | 예약 **인증 확인 중** Redis 장애가 503이고 예약이 그대로 남는지 | `BT/integration/RedisOutageIntegrationTest.java` 89-110행의 5개 요청에 예약 인증 확인이 없다 |
| REQ-15 | 인증 확인 때 출금 계좌가 정지면 거절하는지 | `ScheduledTransferService.java` 191행의 `requireActive`를 지워도 실패할 시험이 없다. 해지 경합 시험에서는 해지가 늘 지므로 이 분기에 닿지 않는다 |
| REQ-02, SEC-05, OPS-03 | 가입 인증과 고액 예약에서 데모 설정이 **꺼졌을 때** 번호가 없는지 | 번호를 확인하는 시험은 모두 설정을 켠다. 끈 경우는 기존 이체만 확인한다(`TransferServiceIntegrationTest` 171행) |
| SEC-03 | 메모·계좌번호의 SQL 문자열 | 명세가 지정한 `ScheduledTransferApiIntegrationTest`에 없다. HTML은 `history.test.tsx` 22·57행에만 있다 |
| REQ-11 | 내 계좌끼리 이체의 양쪽 방향 | `TransactionHistoryServiceIntegrationTest`의 두 계좌는 서로 다른 고객이다 |
| 완료 기준 6 | 생성한 OpenAPI와 커밋본의 비교 결과 | `checks.json`의 6개 명령, `logs/`, `progress.md`에 없다. CI의 `openapi-drift`에만 있다 |

- 영향: 코드에서 결함은 보이지 않는다. 다만 회귀를 잡지 못하고 완료 기준의 근거가 부족하다.

###### F-6 [미실행] "예정일에 실행" e2e
- 09시 전이라 건너뛰었다(통과 22, 건너뜀 1, 2회 연속). E2E-01, REQ-16·18의 필수 항목이라 이것만으로도 통과를 권고할 수 없다.
- 위 수정을 마친 뒤 09:00(KST) 이후 전체 e2e를 2회 실행해야 한다.

##### 2. 개선 (완료를 막지 않는다)

- **I-1 문서의 설정 이름 오류:** `docs/01_J-Bank_요구사항명세서.md` 174행과 `docs/03` 337행의 `jbank.signup.phone.demo-expose`는 실제로 `jbank.signup.phone-verification.demo-expose`다(`application.yml` 37-39행). 환경변수 이름은 맞다.
- **I-2 멱등키 유효기간:** `docs/03` 68행은 24시간 뒤 같은 키를 새 요청으로 처리한다고 한다. 코드는 유니크 제약으로 계속 처음 결과를 준다. 이번에 고친 절이므로 함께 바로잡는 것이 좋다.
- **I-3 개발일지의 증거:** "잠금을 빼면 경합 시험 5개가 실패"는 `progress.md`에도 같은 문장만 있고 로그가 없다. 프론트처럼 `logs/`에 남기는 것이 좋다.
- **I-4 받는 쪽 내역:** 인증 대기·취소된 이체가 **받는 사람** 내역에도 나온다(`BE/transfer/service/TransactionHistoryService.java` 103-134행). 이제 보낸 사람 이름과 계좌번호도 보인다. 시험은 보낸 쪽만 본다. 의도인지 정하고 시험을 두는 것이 좋다.
- **I-5 남은 시간:** 예약과 송금 모두 재요청 응답에서 만료를 새로 3분으로 센다(`otpExpiry()`). 예약은 서버의 `otpExpiresAt`을 쓰면 된다.
- **I-6 이체 인증 경합 시험:** `BT/concurrency/TransferOtpRaceScenarioTest.java` 84행은 `successes <= 1`이라 완료가 늘 0건이어도 통과한다. 최소 1회 성공하는 경우를 더하면 의미가 분명해진다.
- **I-7 응답 유실 e2e:** 응답 유실은 Jest에만 있다. F-1이나 F-2 하나를 e2e로 두면 E2E-03의 근거가 강해진다.
- **I-8 워커 설정의 설명:** `application.yml` 기본 프로파일에서 켜져 local에서도 돈다. "운영 api에서만"이라는 설명과 다르다. 동작은 e2e 전제와 맞다.

##### 3. REQ별 판정

"통과"는 코드와 시험 본문을 읽었고 verify-002에서 해당 시험이 통과했다는 뜻이다.

| REQ | 구현 위치 | 시험·증거 | 판정 |
| --- | --- | --- | --- |
| 01 | `IdempotencyKeyFormat`, `WithdrawalService.withdrawOnce`, `ProductService.subscribe` | `IdempotencyKeyFormatIntegrationTest` 22건, 수정 전 실패 기록 | 통과 |
| 02 | `PhoneVerificationService`, `FixedWindowRateLimiter` | `PhoneVerificationIntegrationTest` 24건, `RedisOutage…`, `CustomerScreensLog…` | 구현 이상 없음. 데모 끔 시험 누락(F-5) |
| 03 | `OneTimeCodeStore`(Lua) | 동시 20건에서 비교 5회 | 통과 |
| 04 | `SignupService`, `CustomerService` | 동시 10건, 롤백 뒤 재시도, 시드, `SignupServiceTest` 3건 | 통과 |
| 05 | `FE/app/signup/*`, `accounts/open` | `signup.test.tsx`, `e2e/signup.spec.ts` | 통과 |
| 06 | 공통 컴포넌트와 색 토큰 | 화면 검사: 수정 전 2/49 → 뒤 51/0(통과/실패) | 통과 |
| 07 | `FE/app/login/*` | `menu-products.test.tsx`, `e2e/auth.spec.ts` | 통과 |
| 08 | `RecipientService`, `RecipientLookupLimit` | `RecipientLookupIntegrationTest` 7건, 예약 등록과 섞은 30·31회 | 통과 |
| 09 | `FE/app/accounts/[accountId]/transfer/*` | `transfer.test.tsx`, `e2e/transfer.spec.ts` | **수정 필요**(F-1·3·4) |
| 10 | `TransactionRepository.findRecentRecipients` | `RecipientLookup…`, 10만 건 실행 계획 | 통과 |
| 11 | `TransactionHistoryService`, V21 | `TransactionHistoryServiceIntegrationTest` 10건 | 구현 이상 없음. 양쪽 방향 시험 누락(F-5) |
| 12 | `FE/app/history`, 계좌별 내역 | `history.test.tsx` | 통과 |
| 13 | `FE/app/menu`, 탭, `next.config.mjs` | `menu-products.test.tsx`, 화면 검사의 주소 이동 | 통과 |
| 14 | `FE/app/products/*`, `contracts` | `menu-products.test.tsx`, 화면 검사 | 통과 |
| 15 | `ScheduledTransferService`, `ScheduledTransferOtp` | API 10건, 경합 10건 | 서버 이상 없음. 시험 누락(F-5), 화면(F-2) |
| 16 | `ScheduledTransferExecutor`, `Runner`, `Worker` | 워커 13건, 경합 20회, 설정 3건 | 서버 통과. e2e 미실행(F-6) |
| 17 | 같은 곳(재시도·실패 확정) | 부족, 23시, 날짜 넘김, 강제 실패, 덮어쓰기 방지 | 통과 |
| 18 | 같은 곳(밀린 회차) | 두 달치 순서, 앞 회차 재시도 중 대기 | 서버 통과. e2e 미실행(F-6) |
| 19 | `ScheduledTransferService.cancel/list` | 404, 실행·취소 양방향 순서 고정, 화면 시험 | 통과 |
| 20 | `AccountService.close` | 등록·인증 확인과 해지 각 20회, `e2e` 해지 거절 | 통과 |
| 21 | `FE/app/scheduled-transfers/new` | `scheduled-transfer.test.tsx`, e2e | **수정 필요**(F-2·3) |

##### 4. 요청한 확인 항목

- **돈·동시성:** 등록·인증·실행·취소·해지의 잠금 순서에서 교착이나 이중 출금 경로를 찾지 못했다. 예약 시험은 매번 회차와 거래, 잔액과 원장, 해지 계좌의 예약을 검사한다.
- **로그:** TRACE에서 본문 로그가 실제로 찍혔는지 먼저 확인한 뒤 민감값 0건을 본다. 헛통과 구조가 아니다.
- **권한:** 새 API 전부에 미인증·운영자 거절과 DB 불변을 본다. 새 변경 API의 CSRF는 예금주 조회, 예약 등록·취소를 직접 확인하고 예약 인증 확인은 빠졌다. 예약의 남의 것은 404로 확인한다.
- **화면의 늦은 응답·새로고침·가입 뒤 뒤로 가기:** 이상을 찾지 못했다. 응답 유실만 F-1~F-4다.
- **결함을 잡는 시험인가:** 취소 경합은 실제 락 대기를 확인하고, 롤백은 DB 트리거로 만든다. 예외는 F-2의 고정된 오답, F-5, I-6이다.
- **실행 증거:** `checks.json`은 6개 명령 모두 종료 코드 0이고 검사 중 파일 변경이 없다. 모두 실제 검사 명령이다. Jest는 140건 통과, 백엔드 결과 XML에는 실패·오류·건너뜀이 0건이다. 앞선 e2e 실패 2회와 원인은 `logs/e2e-night.md`에 남아 있다.
- **문서:** ADR 0018, `docs/02`, `docs/05`, `docs/08`의 갱신 안내, `docs/11`, Swagger 안내는 구현과 맞다. 틀린 곳은 `docs/04` 291행(F-2)과 232행(F-4), `docs/03` 72행(F-4), I-1, I-2다.

##### 5. 적용 기준과 제외

- 적용: FE-01~06, BE-01~05·07·08, OPS-03, OPS-07 일부, SEC-01~05·08, E2E-01~06
- 제외가 타당함
  - FE-07(성능 예산 없음), BE-06(외부 호출 없음), AI(기능 없음)
  - OPS-01·02·04·06·08, SEC-06·07(해당 설정·의존성 변경 없음), OPS-05(배포는 후속, 순서는 ADR에 기록)
  - 부하 테스트(즉시 이체의 락 경로가 그대로이고 SQL 수·실행 계획으로 대신함)

##### 6. 이전 지적

결과 리뷰의 이전 지적은 없다. 계획 검증 5회차의 개선 N-1(인증번호 필드 이름을 `otpCode`로)은 반영됐다.

##### 7. 확인하지 못한 범위

- F-1~F-4의 실제 화면 재현, 백엔드 전체 건수 541의 합산
- 개발일지 조회 SQL의 실행 결과, 뉴욕 시간대 확인, 잠금 제거 실험(기록 문장만 있음)
- OpenAPI 문서·프론트 타입이 실제 API와 글자까지 같은지. 새 경로와 주요 필드가 있는 것만 봤다.
- `SensitiveRecordMaskingTest`, `SignupServiceTest`, `Race`의 본문, 성능 스크립트의 동작
- 운영 환경과 운영 DB의 선점된 키

##### 8. 재리뷰에 필요한 것

1. F-1~F-4 수정과 끊김 시험. F-4를 한계로 남기려면 사용자의 결정
2. F-5의 시험 5종과 OpenAPI 비교 기록
3. 새 snapshot의 verify와 09:00(KST) 이후 전체 e2e 2회 연속 통과(건너뜀 0)
4. 틀린 문서 수정(`docs/03`, `docs/04`, 가능하면 I-1·I-2)

### 2회차: 수정 필요

#### customer-screens 결과 리뷰 2/3회차 (재리뷰)

##### 판정: 수정 필요

- 1회차 지적 F-1, F-2, F-3, F-5는 해결됐다. F-4는 일부 경로가 남았고 F-6은 미실행이다.
- 새 중요 지적은 3건(N-1~N-3)이다. 모두 "응답을 기다리는 동안 화면을 떠나거나 돌아온" 경우이고, 코드를 읽어 도출했다. 실행해서 재현하지는 않았다.
- 차단 지적은 없다.

| 항목 | 내용 |
| --- | --- |
| 모드 / 작업 | 결과 리뷰 2/3 / customer-screens |
| snapshot | `07cdc5de…ffec` (verify-004, HEAD `445c87a`, dirty 아님). state.json의 `review_pending`과 같다 |
| 읽은 기준 | FE-01~06, BE-01~05·07·08, OPS-03·07, SEC-01~05·08, E2E-01~06 (상세 기준은 표의 행만 검색해 읽음) |
| 증거 | checks.json의 6개 명령 종료 코드 0. Jest 157건 통과. 백엔드는 BUILD SUCCESSFUL이고 XML에 실패·오류·건너뜀이 0건이다. `.claude/checks.json`은 실제 앱 검사다 |

##### 1회차 지적별 확인

| 지적 | 결과 | 근거 |
| --- | --- | --- |
| F-1 | 해결 | `otp/page.tsx` 67~96행이 보내기 전에 "모름"으로 바꾸고, 뒤이은 409·410과 시간 만료에도 유지한다. Jest 3건, e2e 25번 |
| F-2 | 해결 | `scheduled-transfers/new/page.tsx` 168~198행이 예약을 조회해 판단하고, 모르면 목록으로 보낸다. Jest 6건 |
| F-3 | 해결 | 송금·가져오기·예약 모두 `CANCELLED`를 분기한다. 송금과 예약은 시험이 있고, 가져오기 분기는 시험이 없다 |
| F-4 | **일부 미해결** | 응답이 끊긴 뒤 뒤로 갔다 오는 기본 경로는 해결됐다(e2e 24번이 DB 건수로 확인). N-1과 N-3 경로가 남았다 |
| F-5 | 해결 | Redis 장애 503과 예약 유지, 출금 계좌 정지, 데모 끔 2건, SQL 문자열, 내 계좌끼리 양방향 시험이 XML에 통과로 있다. `openapi-check.md`도 있다 |
| F-6 | **미실행** | 5차 묶음까지 12번 시험이 건너뜀이다. 기록은 정직하게 미실행으로 돼 있다 |
| I-1, I-2, I-3, I-8 | 해결 | 설정 이름과 주석, `docs/03` 68행, `mutation-backend.md` |
| I-6 | 해결 | 새 시험이 완료 1건과 나머지 19건 `TXN_005`를 정확히 요구한다. verify-003이 이 시험 하나로 실패한 기록도 있다 |
| I-7 | 해결 | 서버는 처리하고 응답만 끊는 e2e 2건 |
| I-4 | 보류 | 사용자에게 물을 사항이다. 완료를 막지 않는다 |
| I-5 | 유지 타당 | 서버가 먼저 만료하므로 화면이 틀린 결과를 말하지 않는다 |

##### 남은 지적

###### N-1 [중요] 응답 전에 화면을 떠나면, 늦게 온 성공이 키를 조용히 지워 두 번 보낼 수 있다
- 기준: FE-03, E2E-03, REQ-09 (F-4의 남은 경로)
- 위치: `apps/frontend/lib/money-request.ts` 56~58행, `transfer/confirm/page.tsx` 86~92행과 116~124행
- 근거
  1. 보내기를 누르고 응답 전에 뒤로 간다. 뒤로·취소 버튼은 전송 중에도 눌린다.
  2. 입력 화면에 있는 동안 `COMPLETED`가 온다. `send()`가 `forgetUnresolved`로 키를 지우고 `wizard.reset()`이 돈다.
  3. 확인 화면은 이미 사라져 `setResult`가 아무것도 보여주지 않는다.
  4. 다시 확인 화면으로 가면 안내가 없고, 보내기를 누르면 새 키로 나간다.
- 영향: 첫 이체가 됐다는 말을 못 들은 고객이 같은 이체를 한 번 더 보낸다. 출금·입금·가져오기·예약도 화면을 완전히 떠나면 같다.
- 시험의 빈틈: "응답을 기다리는 동안 나갔다 와도 같은 멱등키" 시험은 끝나지 않는 Promise를 써서 이 경우를 잡지 못한다.
- 수정: 결과를 화면에 보여준 뒤에만 키를 지운다. 화면이 사라졌으면 키를 남긴다. `forgetUnresolved`는 키까지 같을 때만 지운다.
- 시험: 보내기 → 화면 나감 → 응답 성공 → 다시 보내기에서 키가 하나인지 확인. 송금과 출금에 필요하다.

###### N-2 [중요] 늦게 온 응답이 바뀐 입력 위에 덮여, 실제와 다른 금액·받는 사람을 보여준다
- 기준: FE-03("오래된 응답이 최신 상태를 덮지 않고"), REQ-09·21
- 위치와 근거

| 화면 | 위치 | 벌어지는 일 |
| --- | --- | --- |
| 고액 송금 | `confirm/page.tsx` 69~79행 | `setPendingOtp`가 거래 ID만 바꾸고 이름·계좌·금액은 바꾸지 않는다. A(1,100만 원) 전송 중 뒤로 가 B(1,200만 원)를 넣으면, 늦은 A 응답이 인증 화면으로 보낸다. 화면은 B인데 인증하면 A가 나가고 "B를 보냈어요"라고 한다 |
| 입출금 | `components/cash-page.tsx` 92행 | 완료 문구가 보낸 금액이 아니라 현재 입력값(`amountValue`)을 쓴다. 전송 중 금액 단계로 돌아가 숫자를 바꾸면 틀린 금액이 나온다 |
| 예약 등록 | `scheduled-transfers/new/page.tsx` 102~121행, 298~313행, 361행 | 전송 중 앞 단계로 가 내용을 바꿔도 `finish`가 완료·인증 화면으로 보내고 바뀐 값을 보여준다 |

- 추가 영향: 전송 중 나가서 로그아웃하면 `use-logout.ts`가 비운 뒤에 늦은 응답이 거래 ID와 데모 번호를 저장소에 다시 넣는다. 가져오기는 앞 고객의 이름·계좌번호까지 넣는다(84~99행). 다음 고객의 일반 흐름에서 보이는 경로는 찾지 못했지만, 로그아웃 때 비운다는 약속(FE-06)과 어긋난다.
- 수정: 보낸 시점의 값을 결과·인증 정보와 함께 저장한다. 화면이 사라졌으면 저장소 변경과 이동을 하지 않는다. 전송 중 앱의 뒤로·취소를 막으면 창이 줄지만, 브라우저 뒤로가기가 남아 그것만으로는 부족하다.
- 시험: 위 세 화면에서 전송 중 내용을 바꾼 뒤 응답 도착, 로그아웃 뒤 응답 도착.

###### N-3 [중요] 메모를 쓴 고액 이체는 인증 응답이 끊긴 뒤 새 키가 된다
- 기준: E2E-03, REQ-09 (F-4의 남은 경로)
- 위치: `confirm/page.tsx` 69~80행. 메모는 116~119행의 앱 뒤로가기에서만 저장된다.
- 근거
  1. 메모 "점심"으로 보내고 인증 화면으로 간다. 이때 메모는 저장소에 남지 않는다.
  2. 인증 응답이 끊기고 서버는 이체를 완료한다.
  3. 뒤로 가면 `transfer/page.tsx` 106행이 빈 메모를 넣는다.
  4. 내용이 달라져 기억한 키를 찾지 못하고, 안내 없이 새 이체가 만들어진다.
- 영향: 고객은 같은 이체를 이어 간다고 생각하고 새 인증번호를 넣어 1천만 원 초과 이체를 두 번 보낼 수 있다. 확인 화면에서 응답이 끊긴 뒤 브라우저 뒤로가기를 써도 메모가 사라져 같다.
- 시험의 빈틈: "처음 키로 이어 간다" 시험과 e2e에 메모가 없다.
- 수정: 보내기를 누를 때 메모를 저장소에 넣는다. 메모가 있는 경우를 두 시험에 더한다.

###### F-6 [중요, 미실행] 예정일 실행 e2e
- 기준: E2E-01, REQ-16·18·19
- 필요한 것: 09:00(KST) 이후 전체 e2e 2회 연속 통과 기록. N-1~N-3을 고친 뒤의 코드로 돌려야 한다.

###### 개선 (완료를 막지 않음)

| ID | 위치 | 내용 |
| --- | --- | --- |
| I-9 | `money-request.ts` 62행, `otp/page.tsx` 89행 | 코드가 있는 500(`COMMON_006`)을 확정된 거절로 본다. 서버의 공통 처리기는 커밋 결과를 모르는 오류도 이 코드로 준다. 그 뒤 시간이 다 되면 "빠져나가지 않았어요"라고 한다. 5xx는 "모름"으로 두는 편이 안전하다 |
| I-10 | `money-request.ts` 29행 | 거래내역에서 완료를 확인한 뒤 같은 이체를 일부러 또 보내면, 처음 결과를 받아 "보냈어요"가 나온다. 누르기 전 안내는 있다. 완료 화면에서도 "앞서 보낸 이체"라고 구분하면 좋다 |
| I-11 | `TransferService` 77~80행, `docs/11` | 고액 등록 응답이 끊긴 뒤 이어 가면 데모 번호가 오지 않아, 데모 환경에서는 만료될 때까지 끝낼 수 없다. API 문서에는 있지만 한계 목록에는 없다 |
| I-12 | `logs/screens-after.md` 4행, 63행 | "화면 코드 변경 없음"이 지금과 맞지 않고, 재실행은 결과 한 줄뿐이다. 커밋·시각·출력을 남겨야 한다. N-1~N-3 수정 뒤 다시 돌릴 때 함께 고치면 된다 |
| I-13 | `pull/page.tsx` 83~104행 | 가져오기의 `CANCELLED`, 인증 이동, 키 유지에 단위 시험이 없다 |

##### 이번 수정의 회귀 확인

문제없다고 본 것:
- **이미 쓴 번호 표시**: 비교와 표시가 Lua 하나로 묶였고 유효시간을 유지한다. 완료 처리가 실패해 번호만 쓰인 경우에도 1분 주기 정리가 지급정지를 푼다. compose와 CI의 Redis가 7이라 `KEEPTTL`을 쓸 수 있다.
- **예약 상태 조회**: 첫 요청이 아직 커밋 전이면 `PENDING_OTP`가 돌아오고, 다시 등록 대신 목록으로 보낸다.
- **취소 버튼 이동**: `leavingRef`로 되돌아가기를 막고, 두 화면의 시험이 있다.
- **다른 고객의 키**: 로그아웃과 세션 만료(페이지 새로 열림) 모두 메모리를 비운다. 서버도 이체는 출금 계좌 소유자를, 예약은 고객별 키를 확인한다.
- **문서**: `docs/03`, `docs/04`, `docs/11` 22번은 구현과 맞는다. 다만 "같은 내용이면 같은 키"라는 설명은 N-1·N-3을 고쳐야 완전히 맞는다.

##### REQ별 판정

"유지"는 이번에 바뀐 부분이 없어 회귀 시험 통과만 확인했다는 뜻이다.

| REQ | 판정 | 비고 |
| --- | --- | --- |
| 01 | 충족(유지) | 멱등키 시험 22건 통과 |
| 02, 03, 04 | 충족 | 데모 끔, Redis 장애, 이미 쓴 번호 처리 확인 |
| 05, 07 | 충족(유지) | |
| 06 | 충족, 증거 보강 필요 | I-12 |
| 08, 10 | 충족(유지) | |
| 09 | **미충족** | N-1, N-2, N-3 |
| 11 | 충족 | 내 계좌끼리 양방향 추가. I-4는 사용자 확인 대기 |
| 12, 13, 14 | 충족(유지) | 13의 로그아웃은 N-2의 늦은 응답만 남음 |
| 15 | 충족 | 추가 시험 확인 |
| 16, 18 | 서버 시험 충족, **e2e 미실행** | F-6 |
| 17, 20 | 충족(유지) | |
| 19 | 서버·단위 충족, **실행 결과 e2e 미실행** | F-6 |
| 21 | **미충족** | N-2(예약 등록), N-1(화면을 떠난 경우) |

##### 적용 제외 항목

BE-06, FE-07, SEC-06·07, OPS-01·02·04·05·06·08, 부하 테스트, AI 제외는 이유가 여전히 타당하다. 이번 수정이 외부 호출·의존성·배포 설정을 바꾸지 않았다.

##### 확인하지 못한 범위

- 명령을 실행하지 않았다. 시험·e2e·화면 확인·일부러 망가뜨린 실험의 결과는 저장된 기록으로만 봤다.
- 로그 해시와 snapshot을 다시 계산하지 않았고, e2e 5차 묶음이 돌린 커밋도 기록에 없어 대조하지 못했다.
- 1회차 보고서 원문(review.md)이 작업 폴더에 없어 전달받은 요약으로 대조했다. 완료 전에 원문 보존이 필요하다(testing-policy).
- 이번에 바뀌지 않은 화면과 서버 코드는 다시 정독하지 않았다.

##### 마지막 회차 전에 할 일

1. N-1, N-2, N-3 수정과 시험 추가. 새 시험이 수정 전 코드에서 실패하는지도 기록한다.
2. `verify` 재실행과 화면 확인 재실행(출력 보존).
3. 09:00(KST) 이후 전체 e2e 2회.

### 3회차: 통과 권고

#### customer-screens 결과 리뷰 3/3회차 (마지막 재리뷰)

##### 판정: 통과 권고

- 2회차의 막는 지적 N-1, N-2, N-3, F-6은 해결됐다. 남은 차단·중요 지적은 없다.
- 새 개선 지적은 4건(I-14~I-17)이고 완료를 막지 않는다. I-14와 I-15는 좁은 조건에서 돈이 두 번 나갈 수 있으므로 후속 작업으로 먼저 고치기를 권한다.
- 명령을 실행하지 않았다. 코드와 저장된 기록만 읽었다.

| 항목 | 내용 |
| --- | --- |
| 모드 / 작업 | 결과 리뷰 3/3 / customer-screens |
| snapshot | `0907b8a4…40f8` (verify-006, HEAD `1f3e33d`, dirty 아님, 검사 중 변경 없음). state.json의 `review_pending`과 같다 |
| 적용 기준 | FE-01~06, BE-01~05·07·08, OPS-03, OPS-07(일부), SEC-01~05·08, E2E-01~06 |
| 읽은 자료 | task·progress·review·state, testing-policy, 상세 기준 중 frontend.md와 e2e.md, 이번에 바뀐 프론트 화면과 시험, `TransactionHistoryService`, 로그 6종, verify-006 로그, 시험 XML 요약 |

##### 1. 2회차 지적별 확인

| 지적 | 결과 | 근거 |
| --- | --- | --- |
| N-1 떠난 뒤 온 성공이 키를 지움 | 해결. 좁은 틈은 I-14 | `apps/frontend/lib/money-request.ts` 79~83행: 화면에 있을 때만 키를 지운다. 20~22행: 키까지 같아야 지운다. 이체 인증은 `otp/page.tsx` 88행, 예약 인증은 `scheduled-transfers/new/page.tsx` 177행. 시험은 송금·출금·가져오기·예약·이체 인증에 있다 |
| N-2 늦은 응답이 바뀐 입력에 섞임 | 해결 | 송금은 떠났으면 저장소와 화면을 바꾸지 않는다(`confirm/page.tsx` 69, 119, 124행). 입출금과 예약은 보내는 동안 뒤로가기를 막고, 가져오기는 고르는 칸을 막는다. 새 입력 보호와 로그아웃 뒤 응답 시험이 있다 |
| N-3 메모가 있으면 새 키 | 해결 | `confirm/page.tsx` 62행이 보낼 때 메모를 저장하고 `transfer/page.tsx` 106행이 되살린다. Jest는 메모 있음·없음 둘 다, e2e 24번은 메모 "점심"으로 DB 건수까지 본다 |
| F-6 예약 실행 e2e 미실행 | 해결 | `logs/e2e.md`: 09:05와 09:07(KST)에 각각 25건 통과, 건너뜀 0. 12번 시험은 실행 1건, 잔액 23,000원, 내역, 취소를 DB와 대조한다 |
| I-9 500을 거절로 봄 | 해결 | `isOutcomeUnknown`이 5xx를 "모름"으로 본다. 시험 2건 |
| I-10 이어 간 결과 구분 | 해결 | 송금·입출금·가져오기·예약의 완료 화면에 안내가 있다 |
| I-11 데모 번호 | 해결 | `docs/11` 23번 |
| I-12 화면 확인 기록 | 해결 | `logs/screens-after.md`에 커밋 `5719e82`, 시각, 전체 출력(통과 51, 실패 0) |
| I-13 가져오기 시험 | 해결 | 취소, 인증 이동, 키 유지 3건 |
| I-4 받는 쪽 내역 | 사용자 답 대기 | 아래 3절 |

새 시험의 효과도 기록돼 있다. 수정 전 화면 코드에서는 169건 중 11건이 실패했다(`logs/mutation-frontend.md`).

##### 2. 이번 수정의 회귀 확인

| 걱정한 결함 | 결과 |
| --- | --- |
| 돈이 두 번 나감 | 일반 경로에서는 찾지 못했다. 좁은 조건 두 가지는 I-14, I-15 |
| 보내지 않은 돈을 보냈다고 함 | 찾지 못했다. `CANCELLED`는 완료로 가지 않는다. 남겨 둔 키로 처음 결과를 받으면 누르기 전과 완료 화면 모두에 안내가 나온다 |
| 다른 거래의 정보가 섞임 | 늦은 응답 경로는 막혔다. 가져오기 인증에서 뒤로 간 경우는 I-16 |
| 화면에서 나갈 수 없음 | 찾지 못했다. 뒤로가기는 요청을 보내는 동안만 막히고, 입출금과 예약에는 그때도 취소 버튼이 있다 |

##### 3. 남은 지적 (모두 개선, 완료를 막지 않음)

###### I-14 입출금·가져오기는 버튼으로 나가는 순간을 "떠남"으로 치지 않는다
- 기준: FE-03, E2E-03
- 위치: `apps/frontend/components/cash-page.tsx` 123·134행, `apps/frontend/app/accounts/[accountId]/pull/page.tsx` 166행
- 근거: 송금·인증·예약은 누르는 즉시 `onScreen.current = false`로 바꾼다. 이 두 화면은 사라질 때만 바뀐다. 출금 중 "취소"를 누르고 이동이 끝나기 전에 성공이 오면, 완료 화면이 잠깐 보인 뒤 계좌 화면으로 가고 키는 지워진다.
- 영향: 취소됐다고 생각한 고객이 같은 출금을 안내 없이 새 키로 다시 할 수 있다.
- 개선으로 본 이유: 응답이 이동 중의 짧은 시간에 와야 한다. 완료 화면이 잠깐이라도 나오고, 잔액도 새로 조회된다. 두 번째 출금은 고객이 금액부터 다시 입력해야 한다.
- 수정·시험: 두 화면의 나가는 버튼에서도 `onScreen.current = false`로 바꾼다. "취소를 누른 뒤, 화면이 사라지기 전에 성공 도착" 시험을 더한다. 지금 출금·가져오기 시험은 화면이 완전히 사라진 경우만 본다.
- progress.md의 "모두 적용"과 `money-request.ts` 38행의 주석은 이 두 화면에서는 아직 맞지 않는다.

###### I-15 인증이 아직 처리 중일 때 이어 가면 "결과 모름"이 풀린다
- 기준: FE-03, E2E-03
- 위치: `confirm/page.tsx` 70~81행, `otp/page.tsx` 50행, `scheduled-transfers/new/page.tsx` 123행
- 근거
  1. 인증 요청이 서버에서 오래 걸리는 동안 고객이 나갔다가 같은 이체를 다시 보낸다.
  2. 서버가 아직 `PENDING_OTP`라고 답하면 키가 지워지고, 새 인증 화면은 `uncertain=false`로 시작한다.
  3. 그 뒤 첫 인증이 완료됐는데 번호를 넣지 않고 시간이 다 되면 "돈은 빠져나가지 않았어요"가 나온다.
- 영향: 고액 이체를 한 번 더 보낼 수 있다. 서버 처리가 고객이 다시 보내는 데 걸리는 시간보다 길어야 하므로 드물다. 번호를 다시 넣으면 `TXN_005`로 거래내역 안내가 나온다.
- 수정·시험: `resumed`를 인증 화면에 넘겨, 이어 간 이체면 처음부터 `uncertain`으로 둔다. "이어 간 `PENDING_OTP` 뒤 시간 만료" 시험을 더한다.

###### I-16 가져오기 인증에서 뒤로 가면 송금 입력에 내 계좌가 받는 사람으로 채워진다
- 기준: FE-02
- 위치: `pull/page.tsx` 90~97행, `otp/page.tsx` 124~127행, `transfer/page.tsx` 24~27행
- 근거: 저장소의 `accountId`가 현재 계좌이고 받는 계좌도 현재 계좌다. 뒤로 간 뒤 그 계좌에서 "이체"를 열면 이 값이 되살아나 금액 단계부터 시작한다.
- 영향: 같은 계좌로 보내는 요청이라 서버가 거절해야 하고 돈은 나가지 않는다. 고객은 헷갈린다. 이번 회차에 생긴 문제인지는 확인하지 못했다.
- 수정: 가져오기에서 온 인증이면 뒤로 갈 때 저장소를 비운다.

###### I-17 `money-request.ts` 64행의 주석 위치
- `left` 설명이 함수와 떨어져 있다. 반환값 옆으로 옮기면 된다.

###### I-4 (사용자 결정 대기)
- 명세가 정하지 않았고 REQ-11·12의 문구를 어기지 않으므로 완료를 막지 않는다.
- 다만 "시작 커밋에도 있던 동작"은 절반만 맞다. 거래가 보이는 것은 전부터지만, **보낸 사람의 이름과 계좌번호가 함께 보이는 것은 이번 작업(REQ-11)으로 생겼다**(`TransactionHistoryService.java` 161~175행). 사용자에게 이 차이를 알려야 한다.
- 완료 보고에 미결정으로 남기고, 답을 받으면 받는 쪽 시험을 함께 둔다.

##### 4. 완료 기준 판정

| 기준 | 증거 | 판정 |
| --- | --- | --- |
| 1 멱등키 선점 차단 | `IdempotencyKeyFormatIntegrationTest` 22건, `logs/idempotency-before.md` | 충족 |
| 2 인증·조회·권한·로그 | `PhoneVerification…` 24건, `RecipientLookup…` 7건, `TransactionHistoryService…` 11건, `RoleAccess…` 16건, `CustomerScreensLog…` 1건, `DemoCodeHidden…` 2건, `RedisOutage…` 1건 | 충족 |
| 3 예약 정합성 | `ScheduledTransferRace…` 10건, `Worker…` 13건, `Api…` 12건, `Service…` 7건, 잠금 제거 때 5건 실패 기록 | 충족 |
| 4 화면 | Jest 169건, e2e 25건 2회 연속, 화면 확인 51/0(수정 전 2/49, 통과/실패) | 충족 |
| 5 마이그레이션 | `CustomerScreensMigrationIntegrationTest` 3건 | 충족 |
| 6 verify와 계약 | 6개 명령 종료 코드 0, `logs/openapi-check.md` 차이 없음 | 충족 |

##### 5. REQ별 최종 판정

"유지"는 2회차 뒤 구현이 바뀌지 않아 이번에 코드를 다시 정독하지 않았다는 뜻이다. 앞 회차의 확인과 현재 시험 통과 기록에 근거한다.

| REQ | 구현 위치 | 시험·실행 증거 | 판정 |
| --- | --- | --- | --- |
| 01 | `IdempotencyKeyFormat`, `WithdrawalService.withdrawOnce`, `ProductService.subscribe` | 멱등키 시험 22건 | 충족(유지) |
| 02 | `PhoneVerificationService`, `FixedWindowRateLimiter` | 휴대폰 인증 24건, 데모 끔, Redis 장애 | 충족(유지) |
| 03 | `OneTimeCodeStore` | 휴대폰 인증 시험의 동시 오입력 | 충족(유지) |
| 04 | `SignupService`, `CustomerService` | 휴대폰 인증 시험, `SignupServiceTest` 3건 | 충족(유지) |
| 05 | `app/signup/*`, `accounts/open` | `signup.test.tsx`, e2e 15~18번 | 충족(유지) |
| 06 | 공통 컴포넌트, 색 토큰 | 화면 확인 51/0(커밋 `5719e82`) | 충족 |
| 07 | `app/login/*` | `menu-products.test.tsx`, e2e 5~8번 | 충족(유지) |
| 08 | `RecipientService`, `RecipientLookupLimit` | 예금주 조회 7건 | 충족(유지) |
| 09 | `accounts/[accountId]/transfer/*`, `lib/money-request.ts` | `transfer.test.tsx`, e2e 19~25번 | 충족(I-15 개선) |
| 10 | `TransactionRepository.findRecentRecipients` | 예금주 조회 7건, 실행 계획 3건 | 충족(유지) |
| 11 | `TransactionHistoryService` | 거래내역 11건 | 충족(I-4 결정 대기) |
| 12 | `app/history`, 계좌별 내역 | `history.test.tsx`, e2e 19번 | 충족(유지) |
| 13 | `app/menu`, 탭, `lib/use-logout.ts` | 화면 확인의 주소 이동, 로그아웃 뒤 늦은 응답 시험 | 충족 |
| 14 | `app/products/*`, `contracts` | `menu-products.test.tsx`, 화면 확인 | 충족(유지) |
| 15 | `ScheduledTransferService`, `ScheduledTransferOtp` | 예약 API 12건, 서비스 7건, e2e 13번 | 충족(유지) |
| 16 | `ScheduledTransferExecutor`, `Runner`, `Worker` | 워커 13건, 경합 10건, 설정 3건, e2e 12번 | 충족 |
| 17 | 같은 곳(재시도·실패 확정) | 워커 13건 | 충족(유지) |
| 18 | 같은 곳(밀린 회차) | 워커 13건, 어제 예정분을 실행한 e2e 12번 | 충족 |
| 19 | `ScheduledTransferService` 조회·취소, 목록·상세 화면 | 경합 10건, `scheduled-transfer.test.tsx`, e2e 12번 | 충족 |
| 20 | `AccountService.close` | 경합 10건, e2e 14번 | 충족(유지) |
| 21 | `app/scheduled-transfers/new` | `scheduled-transfer.test.tsx`, e2e 12~14번 | 충족(I-15 개선) |

##### 6. 적용 제외

BE-06, FE-07, SEC-06·07, OPS-01·02·04·05·06·08, 부하 테스트, AI의 제외는 여전히 타당하다. 이번 변경은 프론트 화면·시험·문서뿐이고 외부 호출, 의존성, 배포 설정을 바꾸지 않았다.

##### 7. 확인하지 못한 범위와 증거의 한계

- **백엔드 시험은 verify-006에서 새로 돌지 않았다.** `check-5.log`는 `test UP-TO-DATE`다. 확인한 XML의 실행 시각은 2026-12-24 16:30(UTC)이고 마지막 백엔드 커밋(16:26) 뒤다. 그 뒤 백엔드 변경이 없어 유효하다고 봤다. XML에는 실패·오류·건너뜀이 0건이다.
- e2e는 `e34ad88`, 화면 확인은 `5719e82`에서 돌았다. 그 뒤 HEAD까지의 커밋은 제목으로 보아 모두 하네스 기록이다. 커밋별 diff를 직접 보지는 못했다.
- I-14~I-16은 코드를 읽어 도출했고 화면에서 재현하지 않았다.
- 로그 해시와 snapshot을 다시 계산하지 않았다. 실패 실험(mutation)과 OpenAPI 비교는 기록으로만 봤다.
- 운영 환경과 배포 후 점검 항목은 범위 밖이다.

##### 8. 완료 전에 메인이 할 일

1. 이 보고서를 `review.md`에 3회차로 보존한다.
2. 완료 보고에 I-4의 미결정과 "보낸 사람 이름·계좌번호 노출은 이번에 생김"을 적는다.
3. I-14와 I-15를 후속 작업으로 남긴다. 완료 전에 코드를 고치면 snapshot이 바뀌어 verify와 추가 리뷰가 필요하고, 한도를 다 썼으므로 사용자 허락(review-extend)이 있어야 한다.

## 요구사항별 검증

verifier 3회차의 최종 판정표다. "충족"을 "통과"로 옮기고, 덧붙은 설명은 증거 칸 괄호에 두었다.

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `IdempotencyKeyFormat`, `WithdrawalService.withdrawOnce`, `ProductService.subscribe` | 멱등키 시험 22건 (유지) | 통과 |
| REQ-02 | `PhoneVerificationService`, `FixedWindowRateLimiter` | 휴대폰 인증 24건, 데모 끔, Redis 장애 (유지) | 통과 |
| REQ-03 | `OneTimeCodeStore` | 휴대폰 인증 시험의 동시 오입력 (유지) | 통과 |
| REQ-04 | `SignupService`, `CustomerService` | 휴대폰 인증 시험, `SignupServiceTest` 3건 (유지) | 통과 |
| REQ-05 | `app/signup/*`, `accounts/open` | `signup.test.tsx`, e2e 15~18번 (유지) | 통과 |
| REQ-06 | 공통 컴포넌트, 색 토큰 | 화면 확인 51/0(커밋 `5719e82`) | 통과 |
| REQ-07 | `app/login/*` | `menu-products.test.tsx`, e2e 5~8번 (유지) | 통과 |
| REQ-08 | `RecipientService`, `RecipientLookupLimit` | 예금주 조회 7건 (유지) | 통과 |
| REQ-09 | `accounts/[accountId]/transfer/*`, `lib/money-request.ts` | `transfer.test.tsx`, e2e 19~25번 (I-15 개선) | 통과 |
| REQ-10 | `TransactionRepository.findRecentRecipients` | 예금주 조회 7건, 실행 계획 3건 (유지) | 통과 |
| REQ-11 | `TransactionHistoryService` | 거래내역 11건 (I-4 결정 대기) | 통과 |
| REQ-12 | `app/history`, 계좌별 내역 | `history.test.tsx`, e2e 19번 (유지) | 통과 |
| REQ-13 | `app/menu`, 탭, `lib/use-logout.ts` | 화면 확인의 주소 이동, 로그아웃 뒤 늦은 응답 시험 | 통과 |
| REQ-14 | `app/products/*`, `contracts` | `menu-products.test.tsx`, 화면 확인 (유지) | 통과 |
| REQ-15 | `ScheduledTransferService`, `ScheduledTransferOtp` | 예약 API 12건, 서비스 7건, e2e 13번 (유지) | 통과 |
| REQ-16 | `ScheduledTransferExecutor`, `Runner`, `Worker` | 워커 13건, 경합 10건, 설정 3건, e2e 12번 | 통과 |
| REQ-17 | 같은 곳(재시도·실패 확정) | 워커 13건 (유지) | 통과 |
| REQ-18 | 같은 곳(밀린 회차) | 워커 13건, 어제 예정분을 실행한 e2e 12번 | 통과 |
| REQ-19 | `ScheduledTransferService` 조회·취소, 목록·상세 화면 | 경합 10건, `scheduled-transfer.test.tsx`, e2e 12번 | 통과 |
| REQ-20 | `AccountService.close` | 경합 10건, e2e 14번 (유지) | 통과 |
| REQ-21 | `app/scheduled-transfers/new` | `scheduled-transfer.test.tsx`, e2e 12~14번 (I-15 개선) | 통과 |

## 남은 위험

- I-14, I-15는 응답이 좁은 시간에 와야 하지만 같은 돈을 두 번 보낼 수 있는 경우라 후속 작업에서 가장 먼저 고친다. I-16, I-17도 함께 고친다.
- I-4는 사용자 결정 대기다. 거래가 보이는 것은 전부터였고, 보낸 사람 이름·계좌번호가 함께 보이는 것은 이번 작업에서 생겼다.
- verify-006의 백엔드 시험은 코드가 그대로라 Gradle이 앞선 결과(verify-004)를 재사용했다.
