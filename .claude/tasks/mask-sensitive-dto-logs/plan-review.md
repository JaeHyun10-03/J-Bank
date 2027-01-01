# 계획 리뷰

하네스는 줄 맨 앞의 `대상 계획 지문`·`최종 판정`을 한 번만 읽는다. 지난 회차는 회차 이름을 앞에 붙인다.

## 1회차 (2026-12-24)

(1회차) 대상 계획 지문: d790e23642da247f4b9c8a483c7496e1bbe616c58541ad3be6b161e98b0b2b4f
(1회차) 최종 판정: 통과 권고

### verifier 응답 원문

> ## 계획 리뷰 1회차
>
> - 모드 / 작업: 계획 리뷰 / mask-sensitive-dto-logs
> - 대상: 현재 `/home/user/J-Bank/.claude/tasks/mask-sensitive-dto-logs/task.md`(명세 상태 "확정", 구현 전, snapshot 없음)
> - **판정: 통과 권고.** 차단 0, 중요 0, 개선 5. 개선 1·2는 문구만 고치면 되고, start 전에 반영하기를 권한다.
>
> ### 읽은 자료
> - 작업 문서: task.md, progress.md, `docs/testing-policy.md`, `docs/testing/{backend,security,e2e}.md`, `.claude/checks.json`
> - 코드: `AuthController`, `AuthService`, `GlobalExceptionHandler`, `OtpService`, `AuditLogListener`, main의 record 선언 전체, `logback-spring.xml`, `application.yml`, `backend-ci.yml`
> - 테스트: `FullFlowIntegrationTest`, `AuthControllerTest`
> - 적용 기준: BE-02, BE-03, SEC-01, SEC-05, E2E-06
>
> ### 확인하지 못한 것
> - TRACE 재현과 해법 시험(쿠키 변환, OpenAPI 동일)은 저장소 밖에서 실행한 메인의 기록이다. 코드 구조와는 맞지만 실행 사실은 확인하지 못했다.
> - 사용자 답변(Q-01~03)과 원문 요청은 task.md 기록만 봤고 실제 대화는 보지 못했다.
> - 참고 브랜치 내용은 열어 보지 못했다. `.git/FETCH_HEAD`에 브랜치가 있다는 것만 확인했다.
>
> ### 대조 결과
> - **요청과 REQ:** 가입·로그인·재발급의 TRACE 확인, 본문 로그 존재 확인, 다른 DTO 탐색, 가림 누락 테스트가 REQ-01~07에 있다. 모든 REQ가 AC와 시나리오에 연결된다.
> - **질문:** 제품 동작을 바꾸는 선택(계좌번호, OTP INFO 로그, 커밋 계획)은 답변이 기록돼 있다. 로그인 아이디·고객 ID를 남기는 것은 묻지 않은 선택이지만 근거를 적었고, 원문 완료 조건(비밀번호·실명번호·토큰)과 충돌하지 않는다.
> - **DTO 후보:** main의 record를 모두 대조했다. 계획의 민감값 정의에 해당하는데 빠진 record는 없다. `AuditLogResponse.detail`에는 계좌 ID·금액·상태·등급만 들어간다(`AuditLogListener.java:41-81`). 자유 입력인 `memo`와 `reason`은 민감값 정의 밖이다.
> - **인자 로그:** `@CookieValue`는 `AuthController.java:52` 하나뿐이라는 조사가 맞다. refresh 토큰이 DTO 가림으로 막히지 않는다는 분석도 코드와 맞다.
> - **OTP:** INFO 로그(`OtpService.java:41`)와 `apps/frontend/e2e/helpers.ts:49`의 의존을 확인했다. Q-02의 이유가 타당하다.
> - **검사 명령:** `checks.json`의 백엔드 검사는 실제 `test spotlessCheck`다.
>
> ### 지적(모두 개선)
>
> **1. AC-03 시나리오 문구가 REQ-06과 다르고, 민감한 이름 목록이 없다** (SEC-05, task.md:51, 109)
> - 근거: 109행은 "모든 record를 표식 값으로 만들어 `toString()`에 표식이 없음"이라고 적었다. 그대로 구현하면 Q-01에서 가리지 않기로 한 계좌번호와 `loginId`에서 실패한다. REQ-06은 "민감한 이름의 필드"만 대상으로 하는데 이름 규칙은 적혀 있지 않다.
> - 영향: 결과 리뷰에서 검사 범위가 충분한지 판정할 기준이 없다. `name`(정확히 일치)과 `productName`(대상 아님)의 구분도 모호하다.
> - 수정: 109행을 "민감한 이름의 필드에만 표식"으로 바꾸고 이름 목록과 일치 방식을 적는다.
>
> **2. 수정 전 실패 확인이 누출 때문이 아닌 이유로 실패할 수 있다** (E2E-06, task.md:57, 107, 110)
> - 근거: 수정 전 코드에는 `RefreshToken` 타입이 없다. 테스트가 이 타입을 참조하면 컴파일에서 실패한다. 문자열만 쓰더라도 AC-01이 로그 존재를 먼저 확인하므로 `RefreshToken[`이 없어서 먼저 실패한다.
> - 영향: `red-check.txt`가 refresh 토큰 누출을 잡았다는 증거가 되지 못한다.
> - 수정: 테스트가 새 타입을 직접 참조하지 않게 한다. 재발급은 수정 전후에 모두 찍히는 인자 로그로 존재를 확인하거나, 누출 단언을 따로 실행한다. red-check에는 어떤 값이 누출돼 실패했는지 남긴다.
>
> **3. 형식이 틀린 OTP가 남은 위험에 없다** (SEC-05, task.md:66, 121)
> - 근거: `OtpVerificationRequest.java:7`의 `@Pattern` 검증이 실패하면 `MethodArgumentNotValidException` 메시지에 `rejected value [입력값]`이 들어간다. Spring은 처리한 예외를 웹 DEBUG 로그로 남긴다. Spring 동작에 대한 지식에 근거하며 실행으로 확인하지 않았다.
> - 영향: 형식이 틀린 값이라 유효한 OTP는 아니어서 영향이 작다. 가입·로그인은 빈 값만 거절하므로(`@NotBlank`, `@NotNull`) 해당 없다.
> - 수정: 남은 위험에 한 줄 추가한다. 코드 변경은 필요 없다.
>
> **4. 로그 이스케이프로 누출을 놓칠 수 있다** (SEC-05, task.md:107)
> - 근거: 콘솔은 ECS JSON 형식이다(`logback-spring.xml:8-9`). 따옴표·역슬래시, 그리고 알기로는 `/`도 이스케이프되어 원문 문자열 검색에 걸리지 않는다.
> - 수정: 더미 값에 이런 문자를 쓰지 않거나 로그 메시지를 파싱해 비교한다.
>
> **5. 응답 확인과 명령을 더 구체적으로 적는다** (BE-02, task.md:58, 60, 94)
> - `AuthControllerTest`에는 재발급 테스트가 없고, 기존 통합 테스트도 로그인 응답의 `name`·`csrfToken`을 확인하지 않는다. AC-02의 재발급 증거는 새 통합 테스트뿐이다. 새 테스트에서 로그인·재발급 JSON의 `csrfToken`이 쿠키 값과 같은지 확인하면 REQ-08의 직접 증거가 된다.
> - "OpenAPI 덤프 diff"의 실제 명령을 적는다. 계약의 서버 주소가 `/`라 MockMvc 덤프도 가능해 보인다. PR에서는 `backend-ci`의 `openapi-drift`가 같은 비교를 한다.
>
> ### 적용 제외의 타당성
> - 프론트·AI·DevOps·성능 제외: 타당하다. 화면·배포·쿼리 변경이 없다.
> - BE-01·04~08, SEC-02~04·06~08, E2E-01~05 제외: 타당하다. 쿠키 속성·CSRF·권한을 바꾸지 않고, 쿠키 값 변환은 REQ-04와 SEC-01이 확인한다.
> - 계좌번호, OTP INFO 로그 제외: 사용자 결정으로 기록돼 있고 남은 위험에도 있다. OTP INFO 로그는 기본 설정에서도 노출되므로 완료 보고에 다시 밝혀야 한다.
> - 틀린 JSON·생년월일 제외: 예외 처리 변경이라 별도 작업으로 나눈 이유가 타당하다. 원문 완료 조건의 값과도 겹치지 않는다.
>
> ### 이전 지적
> 없음(최초 회차).
>
> **최종 판정: 통과 권고**

### 메인 처리

개선 5건을 모두 task.md에 반영했다. 테스트 기준이 바뀌어 2회차를 받았다.

## 2회차 (2026-12-24)

대상 계획 지문: e3be35e594dc63795ead468ee9b8d0b224747627425f02e51e095715bf644058
최종 판정: 통과 권고

### verifier 응답 원문

> 모드: 계획 리뷰 2회차(재리뷰 1/2) / 작업 ID: mask-sensitive-dto-logs / 대상: 현재 task.md(명세 상태 확정, 구현 전, snapshot 없음)
>
> ## 읽은 자료
> - task.md, progress.md, docs/testing-policy.md, docs/testing/{backend,security,e2e}.md, .claude/checks.json
> - main의 `com.jbank` record 39개 선언 전부, AuthController, AuthService, AuditLogListener
> - 기준: BE-02, BE-03, SEC-01, SEC-05, E2E-06
>
> 확인하지 못한 범위:
> - 실행 사실: 로그 재현, `RefreshToken` 변환 시험, OpenAPI diff 없음. task.md의 기록만 봤고 로그 파일은 없다.
> - 사용자 답변(Q-01~03)의 진위와 참고 브랜치 내용.
> - 1회차 원문. 작업 폴더에 plan-review.md가 없어 메인이 전달한 요약과 대조했다.
>
> ## 이전 지적별 처리
> | # | 결과 | 근거(task.md) |
> | --- | --- | --- |
> | 1 이름 목록·표식 | 해결 | 55~59행, AC-03 시나리오 115행 |
> | 2 수정 전 실패 확인 | 해결 | 113행(모아서 보고), 116행(`RefreshToken` 미참조, 누출 값 이름) |
> | 3 형식이 틀린 OTP | 해결 | 127행. 미실행임을 명시 |
> | 4 더미 값 이스케이프 | 해결 | 113행 |
> | 5 csrfToken 일치·계약 diff | 해결 | 114행. AuthService가 본문과 쿠키에 같은 값을 쓰므로 성립하는 검사다 |
>
> ## 민감한 이름 목록 대조
> 규칙에 걸리는 record는 정확히 8개이고 범위(36행)와 같다.
>
> | record | 걸리는 필드 |
> | --- | --- |
> | LoginRequest | password |
> | LoginResponse | name, csrfToken |
> | RefreshResponse | csrfToken |
> | AuthResult, AuthService.Tokens | accessToken, refreshToken, csrfToken |
> | CustomerRegisterRequest | name, password, residentRegNo, birthDate, phone, address, occupation, transactionPurpose, fundSource |
> | EddRegisterRequest | transactionPurpose, fundSource, supportingDocumentRef |
> | OtpVerificationRequest | otpCode |
>
> - 누락: 42행에서 가리기로 한 필드 중 빠진 것은 없다.
> - 오탐: 없다. `accessTokenExpiresAt` 3곳은 이름에 `token`이 있지만 OffsetDateTime이라 타입 조건으로 빠진다. `productName`, `loginId`, `customerId`, 계좌번호, `contractNumber`도 걸리지 않는다.
> - `AuditLogResponse.detail`(Map)은 타입상 대상이 아니다. 현재 저장되는 값은 계좌 ID·금액·상태·등급뿐이라 누락이 아니다.
>
> ## 지적
> 차단 0, 중요 0. 아래는 모두 개선이며 완료를 막지 않는다.
>
> 1. **개선 / SEC-05 / task.md 37·51·52·115행: 새 `RefreshToken` record가 누락 검사에서 빠질 수 있다.**
>    - 근거: 검사 목록은 8개뿐이고, 이름 규칙은 클래스 이름이 아니라 필드 이름을 본다. 필드를 `value`로 지으면 걸리지 않는다. REQ-07도 문자열 파라미터만 막는다.
>    - 영향: 나중에 이 타입의 `toString()`이 풀리면 AC-03은 놓친다. AC-01 통합 테스트는 `RefreshToken[***]`와 토큰 0건을 보므로 잡는다. 그래서 중요로 보지 않는다.
>    - 제안: 필드 이름에 `token`을 넣고, 테스트가 타입을 직접 참조하지 않게 유지한다.
>
> 2. **개선 / SEC-05 / 51·115행: 가리지 않은 예시 record와 전체 검색이 충돌할 수 있다.**
>    - 근거: 테스트 클래스도 `com.jbank` 패키지에 있어, 클래스패스 전체를 찾으면 일부러 가리지 않은 예시가 "누락 0개" 검사에 걸린다. 예시 컨트롤러도 같다.
>    - 제안: 전체 검색은 main 클래스로 한정하고, 예시는 검출 함수에 직접 넘긴다고 적는다.
>
> 3. **개선 / 남은 위험 / 127행: 자유 입력 필드가 기록에 없다.**
>    - 근거: `TransferRequest.memo`, `TransactionSummaryResponse.memo`, `AccountStatusChangeRequest.reason`은 사용자가 개인정보를 적을 수 있고 웹 TRACE에 남는다. 42행의 민감 값 정의에는 없으므로 요구사항 위반은 아니다.
>    - 제안: 남은 위험에 한 줄 추가한다.
>
> 4. **개선 / 절차 / testing-policy.md 78·100행: plan-review.md가 없다.**
>    - 1회차와 이번 회차의 실제 응답을 회차와 함께 저장해야 한다. start 전에 처리하기를 권한다.
>
> ## 새 모순 여부
> 반영으로 생긴 모순은 없다. REQ-01~08이 모두 AC와 테스트 시나리오에 연결된다. AC-01의 "수정 전 실패"(63행)와 116행도 맞는다. 원문 요청의 대상·완료 조건이 모두 반영됐고, 중요한 미결정 사항은 보이지 않는다.
>
> ## 적용 제외의 타당성
> - 프론트, AI, DevOps, 성능: 타당. 화면·배포 설정·쿼리·락 변경이 없다.
> - BE-01·04~08, SEC-02~04·06~08, E2E-01~05: 타당. 재발급의 외부 동작은 AC-02로 확인한다.
> - verify의 백엔드 명령은 실제 `gradlew test spotlessCheck`다. OpenAPI diff와 수정 전 실패 확인은 verify에 없으므로 logs/contract-check.txt와 logs/red-check.txt를 반드시 남겨야 한다.
>
> ## 판정: 통과 권고
> 차단·중요 지적이 없고 1회차 개선 5건은 모두 반영됐다. 위 개선 4건은 선택 사항이며, 이것만으로 재리뷰할 필요는 없다.

### 메인 처리

- 개선 1: `RefreshToken`의 필드 이름을 `token`으로 해 누락 검사에 걸리게 한다.
- 개선 2: 전체 검색은 main 클래스로 한정하고, 예시는 검출 함수에 직접 넘긴다.
- 개선 3: 자유 입력 필드(메모·사유)는 개발일지의 남은 위험에 적는다.
- 개선 4: 이 파일로 해결.
