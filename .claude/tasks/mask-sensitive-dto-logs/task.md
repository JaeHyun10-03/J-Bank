# 작업 명세

## 요구사항 구체화

명세 상태: 확정
원문 요청: 고객 인증·가입 DTO의 민감한 값이 Spring MVC 본문 로그에 남는 문제를 고쳐 주세요. 저장소의 `.claude/CLAUDE.md` 작업 절차를 따르세요.
원인: `org.springframework.web`을 DEBUG/TRACE로 켜면 Spring MVC가 요청·응답 본문을 객체의 `toString()`으로 남긴다. record의 기본 `toString()`은 모든 필드를 출력한다. 기본 설정(INFO)에서는 새지 않지만, 로그가 Loki로 모이므로 장애 조사로 켜는 순간 평문이 남는다.
대상: `LoginRequest`(비밀번호), `LoginResponse`·`RefreshResponse`(csrfToken), `CustomerRegisterRequest`(비밀번호·실명번호·연락처·주소). 개인정보가 담긴 다른 DTO도 찾는다.
참고: `claude/brave-noether-qv7pgm`의 `OperatorLoginRequest`·`OtpVerificationRequest`·`TransferDemoOtpIntegrationTest`. 민감한 필드 이름을 가진 DTO가 가림 처리를 했는지 확인하는 테스트도 검토한다.
완료 조건: 웹 로그 TRACE에서 고객 가입·로그인·재발급을 실행해도 비밀번호·실명번호·토큰이 로그에 없다. 본문 로그가 실제로 찍혔는지도 함께 확인한다.
요청 해석: 웹 로그를 TRACE로 켠 상태에서 가입·로그인·재발급의 비밀번호·개인정보·토큰이 로그에 남지 않게 하고, 새 DTO가 가림을 빠뜨리면 테스트가 실패하게 한다.
조사한 사실:
- 재현(2026-12-24, 저장소 밖 복사본에서 `org.springframework.web=TRACE`로 가입·로그인·재발급 실행, 더미 값):
  - `RequestResponseBodyMethodProcessor`(Read)와 `HandlerMethod`(Arguments)가 가입 요청의 비밀번호·실명번호·연락처·주소·이름·생년월일과 로그인 비밀번호(실패한 로그인 포함)를 남긴다.
  - `HttpEntityMethodProcessor`(Writing)가 로그인·재발급 응답의 csrfToken과 로그인 응답의 이름을 남긴다.
  - **`HandlerMethod`가 재발급의 refresh 토큰 원문을 남긴다.** `AuthController.refresh`가 `@CookieValue String refreshToken`으로 받기 때문이다. DTO의 `toString()`을 고쳐도 막히지 않는다.
- 해법 시험(같은 복사본): 파라미터를 `toString()`이 가려진 record로 바꾸면 Spring 기본 변환(문자열 하나를 받는 생성자)으로 동작하고 토큰이 로그에 없다. 쿠키가 없거나 비어도 지금처럼 401이다. `@Parameter(schema = @Schema(type = "string"))`를 붙이면 OpenAPI 계약이 `contracts/openapi/openapi.yaml`과 같다.
- 참고 브랜치는 아직 main에 없다. `OtpVerificationRequest` 가림과 `OtpService`의 OTP 로그 제거가 거기에 있다. main의 `OtpService.issue`는 지금 OTP 코드를 INFO로 남긴다(TRACE와 무관하게 기본 설정에서 노출). SMS 발송이 없어 이 로그가 인증번호를 아는 유일한 경로이고 `apps/frontend/e2e/helpers.ts`도 읽는다. 대체 수단(응답의 데모 인증번호)은 참고 브랜치에만 있다.
- 그 밖의 민감 필드 후보: `EddRegisterRequest`(거래목적·자금출처·증빙 참조), `OtpVerificationRequest`(otpCode), `AuthResult`·`AuthService.Tokens`(토큰 원문, 내부 타입이라 지금은 로그에 찍히지 않음), 계좌번호가 있는 `TransferRequest`·`ProductSubscribeRequest`·`AccountOpenResponse`·`AccountDetailResponse`·`CustomerAccountSummaryResponse`.
- 형식이 틀린 생년월일은 Jackson 예외 메시지에 입력값이 들어가 DEBUG에 남는다. DTO 가림으로는 막히지 않는다. 이때 응답이 400이 아니라 500인 문제도 있다.
- `@CookieValue`로 값을 받는 컨트롤러 파라미터는 `refresh_token` 하나다. `@RequestHeader`는 `Idempotency-Key`뿐이고 `@RequestParam`에는 인증값·신원정보가 없다.
질문하지 않은 이유: 중요한 선택 세 가지는 아래처럼 물었다. 가림 표기(`***`)는 참고 브랜치 방식을 따른다. 로그인 아이디·고객 ID는 참고 브랜치처럼 추적용으로 남긴다. 토큰 원문을 담은 내부 타입(`AuthResult`·`AuthService.Tokens`)은 지금은 찍히지 않지만 같은 규칙으로 가린다(동작 영향 없음).

| 질문 ID | 결정 사항과 영향 | 사용자 답변·근거 | 상태 |
| --- | --- | --- | --- |
| Q-01 | 가림 범위: 인증값+신원정보+EDD / 계좌번호까지 | 2026-12-24 사용자: 신원정보까지만. 계좌번호는 남은 위험으로 기록 | 해결 |
| Q-02 | OTP: 요청 DTO만 가림 / INFO 로그도 제거 | 2026-12-24 사용자: 처음에는 둘 다 수정을 골랐다. 로그가 인증번호의 유일한 경로라는 점을 알린 뒤 다시 물어 "요청 DTO만 가림"으로 바꿨다. INFO 로그 제거는 참고 브랜치 병합 때 적용 | 해결 |
| Q-03 | 커밋 계획(재발급 컨트롤러 파라미터 변경 포함) | 2026-12-24 사용자: 승인, 구현 진행 | 해결 |

## 목표

웹 로그를 TRACE로 켜도 고객 인증·가입의 민감한 값이 로그에 남지 않고, 새 DTO의 가림 누락을 테스트가 잡는다.

## 범위

- 가림 `toString()`: `LoginRequest`, `LoginResponse`, `RefreshResponse`, `CustomerRegisterRequest`, `EddRegisterRequest`, `OtpVerificationRequest`, `AuthResult`, `AuthService.Tokens`
- `AuthController.refresh`의 쿠키 파라미터를 가림 타입 `RefreshToken`으로 변경
- 가림 누락 검사 테스트, TRACE 통합 테스트

## 요구사항

민감한 값은 인증값(비밀번호, access·refresh·CSRF 토큰, OTP), 신원정보(실명번호·연락처·주소·이름·생년월일·직업), EDD 정보(거래목적·자금출처·증빙 참조)다.

| ID | 조건·입력 | 기대 동작·실패 조건 |
| --- | --- | --- |
| REQ-01 | 웹 로그 TRACE에서 고객 가입 성공, 입력 검증 실패(빈 연락처) | 요청 본문 로그가 찍히고, 거기에 비밀번호·신원정보·거래목적·자금출처가 없다 |
| REQ-02 | 웹 로그 TRACE에서 로그인 성공·실패(틀린 비밀번호) | 요청·응답 본문 로그가 찍히고, 입력한 비밀번호(틀린 값 포함)·이름·access·refresh·CSRF 토큰이 없다 |
| REQ-03 | 웹 로그 TRACE에서 재발급 | 인자·응답 본문 로그가 찍히고, 요청에 쓴 토큰과 새로 받은 토큰(access·refresh·CSRF)이 없다 |
| REQ-04 | 재발급 요청의 외부 동작 | 정상 200과 쿠키 세 개 교체, 쿠키가 없거나 비었거나 잘못되면 401 `AUTH_003`. `contracts/openapi/openapi.yaml`이 바뀌지 않는다 |
| REQ-05 | EDD·OTP 요청 객체를 문자열로 바꿈 | 거래목적·자금출처·증빙 참조·OTP 값이 없다 |
| REQ-06 | `com.jbank`의 record가 민감한 이름의 필드(문자열·날짜)를 새로 가짐 | 가리지 않으면 테스트가 클래스·필드 이름을 알리며 실패한다. 만료 시각처럼 값이 아닌 필드는 대상이 아니다. 중첩·private record도 대상이다. 이름 규칙은 아래 "민감한 이름"을 따른다 |
| REQ-07 | 컨트롤러가 `@CookieValue`를 문자열로 받음 | 테스트가 실패한다(인자 로그에 원문이 찍히므로) |
| REQ-08 | JSON 요청·응답 | 필드와 값이 지금과 같다(가림은 `toString()`에만 적용) |

민감한 이름(대소문자 무시, 타입이 문자열이나 `LocalDate`인 필드만):

- 이름에 포함되면 대상: `password`, `token`, `secret`, `otp`, `residentRegNo`, `phone`, `address`, `birthDate`, `occupation`, `transactionPurpose`, `fundSource`, `supportingDocument`
- 정확히 같을 때만 대상: `name`, `customerName` (`productName`은 대상 아님)
- 대상 아님: `accessTokenExpiresAt`(시각 타입), `loginId`, 계좌번호(Q-01)

## 완료 기준

- AC-01(REQ-01~03): TRACE 통합 테스트가 본문·인자 로그의 존재를 먼저 확인한 뒤 전체 출력에서 민감한 값 0건을 확인한다. 수정 전 코드에서는 실패한다.
- AC-02(REQ-04): 재발급 정상·쿠키 없음·빈 값·잘못된 값의 응답 확인, 기존 `AuthControllerTest` 통과, OpenAPI 덤프와 계약 파일의 diff 없음.
- AC-03(REQ-05~07): 가림 누락 검사가 실제 record를 만들어 `toString()`을 확인한다. 가리지 않은 예시를 잡아내는지, 대상 DTO가 실제로 검사 목록에 들어왔는지도 확인한다. 수정 전 코드에서는 실패한다.
- AC-04(REQ-08): 기존 `FullFlowIntegrationTest`·컨트롤러 테스트 통과.
- 하네스 verify 통과.

## 하지 않을 일

- 계좌번호 가림(Q-01), `OtpService`의 INFO 로그 제거(Q-02)
- 형식이 틀린 JSON·생년월일이 Jackson 예외 메시지로 남는 문제와 그 응답이 500인 문제. 예외 처리 변경이라 별도 작업으로 제안한다.
- 로그 설정·Loki 수집 규칙 변경, 다른 로거(SQL 바인딩 등) 점검
- 참고 브랜치의 운영자 DTO(그 브랜치에서 이미 가림)

## 커밋 계획

1. `fix(auth)`: 로그인·재발급 DTO와 내부 토큰 타입의 비밀번호·토큰 가림
2. `fix(auth)`: 재발급 refresh 토큰을 인자 로그에서 가림
3. `fix(customer)`: 가입·EDD 요청의 개인정보 가림
4. `fix(transfer)`: OTP 검증 요청의 인증번호 가림(참고 브랜치와 같은 내용)
5. `test(security)`: 가림 누락 검사와 TRACE 통합 테스트
6. `docs(devlog)`: 개발일지
7. `chore(harness)`: 작업 기록

테스트 커밋이 뒤에 있어 앞의 각 커밋도 빌드가 유지된다.

## 적용 영역과 상세 기준

- 프론트: 해당 없음(화면·응답 변경 없음). 기존 검사는 verify로 회귀만 확인.
- 백엔드·데이터: 적용(API 계약 유지).
- AI: 해당 없음(제품에 AI 기능 없음).
- DevOps: 해당 없음(빌드·배포·로그 수집 설정 변경 없음).
- 보안: 적용(로그의 비밀·개인정보).
- 성능: 해당 없음(아래 성능 테스트 참고).
- 전체 흐름: 적용(회귀).

| 기준 ID | 완료 기준·시나리오 | 기대 결과·수치 목표 | 실행 명령 | 시점 | 증거 위치 |
| --- | --- | --- | --- | --- | --- |
| BE-02 | AC-02·04: 재발급 응답·오류 코드, 계약 유지 | 200/401 `AUTH_003`, 계약 diff 없음 | verify(백엔드), OpenAPI 덤프 diff | 구현 후 | verify 증거, logs/contract-check.txt |
| BE-03 | AC-01·02: PostgreSQL·Redis 컨테이너로 가입·로그인·재발급 | 통합 테스트 통과 | verify(백엔드) | 구현 후 | verify 증거 |
| SEC-01 | AC-02: 없는·빈·잘못된 refresh 토큰 | 401, 인증 우회 0건 | verify(백엔드) | 구현 후 | verify 증거 |
| SEC-05 | AC-01·03: 로그의 비밀·개인정보 | 민감한 값 0건, 가림 누락 record 0개 | verify(백엔드), 수정 전 코드에서 실패 확인 | 구현 후 | verify 증거, logs/red-check.txt |
| E2E-06 | AC-01·04: 버그 재현과 핵심 흐름 | 수정 전 실패·수정 후 통과, `FullFlowIntegrationTest` 통과 | verify(백엔드) | 구현 후 | verify 증거, logs/red-check.txt |
| BE-01·04~08 | 해당 없음: 업무 규칙·동시성·마이그레이션·외부 연동·비동기·권한 변경 없음 | - | - | - | - |
| SEC-02~04·06~08 | 해당 없음: 권한·입력 처리·쿠키 속성·CSRF·의존성·전송·남용 제한 변경 없음 | - | - | - | - |
| E2E-01~05 | 해당 없음: 화면·사용자 흐름 변경 없음 | - | - | - | - |

## 일반 테스트 방법

| 완료 기준 | 시나리오·예상 결과 | 테스트 명령·근거 위치 | 실행 시점 |
| --- | --- | --- | --- |
| AC-01 | `SensitiveLogIntegrationTest`(TRACE, PostgreSQL·Redis): 가입 201·빈 연락처 400, 로그인 200·틀린 비밀번호 401, 재발급 200. `CustomerRegisterRequest[`·`LoginRequest[`·`LoginResponse[`·`RefreshResponse[`·`RefreshToken[***]` 로그가 있고 민감한 값은 출력 전체에 없음. 로그 존재와 값별 누출을 모두 모아서 보고하고(먼저 실패한 항목이 나머지를 가리지 않게), 로그가 JSON이라 더미 값에는 이스케이프되는 문자(따옴표·역슬래시·`/`)를 쓰지 않는다 | verify(백엔드) | 구현 후 |
| AC-02 | 같은 클래스: refresh 쿠키 없음·빈 값·잘못된 값 → 401 `AUTH_003`, 정상 → 쿠키 세 개가 새 값. 로그인·재발급 응답 JSON의 `csrfToken`이 `XSRF-TOKEN` 쿠키 값과 같음(REQ-08). MockMvc로 받은 `/v3/api-docs.yaml`을 파일로 저장해 `diff contracts/openapi/openapi.yaml <덤프>`(임시 덤프 테스트는 저장소 밖 복사본에서 실행) | verify(백엔드), logs/contract-check.txt | 구현 후 |
| AC-03 | `SensitiveRecordMaskingTest`: `com.jbank`의 모든 record를 찾아 민감한 이름의 필드에만 표식 값을 넣고 만들어 `toString()`에 표식이 없음. 가리지 않은 예시 record는 검출, 만료 시각 필드는 미검출. 대상 8개 record가 검사 목록에 있음. `@CookieValue` 문자열 파라미터 0개, 예시 컨트롤러는 검출 | verify(백엔드) | 구현 후 |
| AC-01·03 | 새 테스트를 수정 전 main 코드에 적용하면 실패. 테스트는 새 타입 `RefreshToken`을 직접 참조하지 않아 컴파일이 되고, 어떤 값이 누출됐는지(특히 재발급에 쓴 refresh 토큰) 이름을 남긴다 | logs/red-check.txt | 구현 후 |
| AC-04 | 백엔드 전체 테스트 | verify(백엔드) | 구현 후 |

동시 요청은 해당 없음(공유 상태 변경 없음). 권한 역할 변경도 없다.

## 성능 테스트

- 필요 여부와 이유: 불필요. DB 쿼리·락·처리 경로가 같다. `toString()`은 웹 로그를 DEBUG/TRACE로 켰을 때만 불리고, 쿠키 값 변환은 객체 하나를 만드는 정도다.

## 추가 맥락

- 남은 위험: 계좌번호(웹 TRACE), OTP(INFO 로그, 참고 브랜치 병합 전까지), 형식이 틀린 JSON의 입력값(웹 DEBUG), 6자리 숫자가 아닌 OTP 입력값(검증 예외 메시지, 웹 DEBUG. 유효한 OTP는 아니다. 실행으로 확인하지 않음).
- 참고 브랜치와 겹치는 파일은 `OtpVerificationRequest`이며 같은 내용으로 고쳐 병합 충돌을 피한다.
