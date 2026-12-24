# 검토 결과

## 검토 범위

시작 커밋 80543b0부터 1d6f165까지의 main 코드 10개, 테스트 2개, 개발일지. 기준: BE-02, BE-03, SEC-01, SEC-05, E2E-06.
대상 snapshot: 4017a2a0a168e6ce3a318b53329b4fc9457a7c399d66587af61cb04c73172ed3

## 독립 검증 결과

2026-12-24 결과 리뷰 1회차. verifier 응답 원문:

> ## 결과 리뷰 1회차
>
> - 모드 / 작업 ID: 결과 리뷰(최초) / mask-sensitive-dto-logs
> - 대상 snapshot: `4017a2a0a168e6ce3a318b53329b4fc9457a7c399d66587af61cb04c73172ed3` (evidence/checks.json. HEAD 1d6f165, dirty false, unchanged_during_checks true)
> - **판정: 통과 권고.** 차단 0, 중요 0, 개선 3
>
> ### 읽은 자료
> - 작업 문서: task.md, plan-review.md, progress.md, state.json, docs/testing-policy.md, docs/testing/{backend,security,e2e}.md, .claude/checks.json
> - 코드: 변경된 main 파일 10개, 신규 테스트 2개, JwtTokenProvider, main의 record·`@CookieValue`·`@RequestHeader` 선언 목록, 계약 파일의 재발급 부분
> - 증거: checks.json, changes.txt, check-5.log 전체, check-1·2·3·4·6.log(결과 문구 검색), red-check.txt, contract-check.txt, 테스트 결과 XML
> - 기준: BE-02, BE-03, SEC-01, SEC-05, E2E-06
>
> ### 확인하지 못한 범위
> - 테스트는 직접 실행하지 않았다. snapshot과 로그 해시도 다시 계산하지 못했다. `.git/logs/HEAD`의 마지막 커밋이 checks.json의 head와 같은 것만 확인했다.
> - red-check.txt와 contract-check.txt는 저장소 밖 복사본에서 실행한 메인의 요약 기록이다. 원본 출력과 덤프 파일은 없다. 내용은 수정 전 코드 구조 및 현재 계약 파일과 맞는다.
> - 사용자 답변(Q-01~03)의 진위와 참고 브랜치 내용은 보지 못했다.
>
> ### REQ별 대조
> | REQ | 결과 | 근거 |
> | --- | --- | --- |
> | 01 가입 | 충족 | 결과 XML의 TRACE 로그에 성공(masklog01)·검증 실패(masklog02) 본문이 찍혔고 대상 필드가 모두 `***`다. 검증 예외 로그도 찍혔고, 테스트의 더미 신원정보·비밀번호를 XML 전체에서 검색해 0건이었다 |
> | 02 로그인 | 충족 | 성공·실패의 LoginRequest와 LoginResponse 로그가 있다. 비밀번호(틀린 값 포함)·이름과 JWT 형태(`eyJ`)는 직접 검색해 0건이었다. CSRF는 테스트가 실제 쿠키 값으로 확인한다 |
> | 03 재발급 | 충족 | `Arguments: [RefreshToken[***]`와 RefreshResponse 로그가 있다. 요청에 쓴 토큰과 새 토큰을 모두 테스트가 검사한다 |
> | 04 재발급 외부 동작 | 충족 | 200, 없음·빈 값·잘못된 값은 401 `AUTH_003_REFRESH_TOKEN_INVALID`. 계약 파일은 변경 목록에 없고 `refresh_token`은 `type: string`, `required: false`다. 아래 별도 판단 참고 |
> | 05 EDD·OTP | 충족 | 두 `toString()`이 고정 문자열이고 누락 검사 대상 목록에 있다 |
> | 06 누락 검사 | 충족 | 이름·타입 규칙이 task.md 55~59행과 같다. main 클래스만 검색하고 `AuthService$Tokens`도 확인한다. 가리지 않은 예시 검출, 만료 시각·productName 미검출도 확인한다 |
> | 07 문자열 쿠키 | 충족 | 전체 0건, 예시 컨트롤러 검출. 수정 전에는 `AuthController.refresh`를 잡았다 |
> | 08 JSON 유지 | 충족 | `toString()`만 바꿨고 필드·직렬화 설정은 그대로다. 본문 csrfToken과 쿠키 값의 일치 확인, `FullFlowIntegrationTest` 2건·`AuthControllerTest` 12건 통과 |
>
> ### 실행 증거
> - 6개 검사 모두 종료 코드 0, skipped_checks 없음. 백엔드 명령은 실제 `gradlew test spotlessCheck`다.
> - `:test`는 UP-TO-DATE가 아니라 실행됐다. 결과 XML의 시각(06:38~06:40 UTC)이 verify 시간대 안이다. 실패·오류·건너뜀이 있는 테스트 묶음은 없다.
> - 신규 테스트: 통합 2건, 누락 검사 4건 통과.
> - 수정 전 실패: red-check.txt가 누출된 값을 항목별로 남겼다. 재발급에 쓴 refresh 토큰("로그인 refresh_token")도 있다. 가림 부재가 아니라 실제 누출로 실패했다는 근거가 된다.
>
> ### "쿠키 세 개 교체"와 access 토큰 비교
> **요구사항 위반이 아니다.**
> - REQ-04의 "교체"는 재발급 응답이 세 쿠키를 다시 내려주는 것이다. 테스트는 재발급 응답 자체에서 `access_token` 쿠키를 읽어 비어 있지 않음을 확인하므로 이를 검증한다.
> - `JwtTokenProvider.createAccessToken`은 고객 ID와 초 단위 시각만 담는다. 같은 초에는 같은 문자열이 나온다. 이번 변경 이전부터의 동작이고 이 파일은 바뀌지 않았다.
> - 다름을 단언하면 불안정한 테스트가 된다. 메인의 선택이 타당하다.
> - 다만 task.md 114행의 "쿠키 세 개가 새 값"은 글자 그대로는 검증되지 않았다(개선 1).
>
> ### 지적(모두 개선, 완료를 막지 않음)
> 1. **BE-02 / task.md 114행, SensitiveLogIntegrationTest.java 142~150행**
>    - 근거: 계획 문구는 세 쿠키가 모두 새 값이라고 하지만 access는 존재만 확인한다.
>    - 영향: 완료 보고가 실제 검증보다 넓게 읽힐 수 있다. 기능 결함은 아니다.
>    - 제안: review.md와 완료 보고에 "access는 재발급 여부만 확인, 같은 초면 값이 같을 수 있음"을 적는다. task.md를 고치면 계획 지문이 바뀌므로 권하지 않는다.
> 2. **E2E-06 / logs/red-check.txt 6행**
>    - 근거: 기록은 `Arguments: [RefreshToken[***`인데 테스트 문자열은 `Arguments: [RefreshToken[***]`로 끝난다. 요약을 뽑을 때 `]`에서 잘린 것으로 보이나 확인하지 못했다.
>    - 영향: 누출 항목의 판정에는 영향이 없다.
>    - 제안: 요약 과정에서 잘린 것이 맞으면 review.md에 한 줄 남긴다.
> 3. **SEC-05 / 개발일지 25~29행**
>    - 근거: task.md 127행의 남은 위험 중 "6자리 숫자가 아닌 OTP 입력값(검증 예외 메시지)"이 개발일지에 없다.
>    - 영향: 작다. 유효한 OTP가 아니고 task.md에는 기록돼 있다.
>    - 제안: 완료 보고의 남은 위험에 포함한다.
>
> ### 적용 제외의 타당성
> - 프론트·AI·DevOps·성능: 타당하다. 변경 파일에 화면·배포 설정·쿼리·락이 없다.
> - BE-01·04~08, SEC-02~04·06~08, E2E-01~05: 타당하다. 쿠키 속성·CSRF·권한 코드가 바뀌지 않았다.
> - 계좌번호와 OTP INFO 로그: 사용자 결정으로 기록돼 있다. **OTP는 기본 설정(INFO)에서도 계속 노출되므로** 완료 보고에 반드시 밝혀야 한다.
> - 형식이 틀린 JSON·생년월일: 별도 작업으로 나눈 이유가 타당하고 개발일지에도 있다.
>
> ### 이전 지적(계획 2회차 개선 4건)
> | # | 결과 | 근거 |
> | --- | --- | --- |
> | 1 RefreshToken 필드 이름 | 해결 | `RefreshToken(String token)`이라 이름 규칙에 걸린다. 테스트는 이 타입을 직접 참조하지 않는다 |
> | 2 검색 범위 | 해결 | `DO_NOT_INCLUDE_TESTS`로 한정하고 예시는 검출 함수에 직접 넘긴다 |
> | 3 자유 입력 필드 | 해결 | 개발일지 28행 |
> | 4 plan-review.md | 해결 | 두 회차 응답이 저장돼 있다 |
>
> **최종 판정: 통과 권고**

## 요구사항별 검증

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `customer/dto/CustomerRegisterRequest.java` | `SensitiveLogIntegrationTest` 가입 성공·검증 실패, verify-001/check-5.log | 통과 |
| REQ-02 | `auth/dto/LoginRequest.java`, `auth/dto/LoginResponse.java` | `SensitiveLogIntegrationTest` 로그인 성공·실패, verify-001/check-5.log | 통과 |
| REQ-03 | `auth/jwt/RefreshToken.java`, `auth/controller/AuthController.java`, `auth/dto/RefreshResponse.java` | `SensitiveLogIntegrationTest` 재발급, logs/red-check.txt(수정 전 누출), verify-001/check-5.log | 통과 |
| REQ-04 | `auth/controller/AuthController.java` | `SensitiveLogIntegrationTest` 재발급 200·401, logs/contract-check.txt | 통과 |
| REQ-05 | `customer/dto/EddRegisterRequest.java`, `transfer/dto/OtpVerificationRequest.java` | `SensitiveRecordMaskingTest`, verify-001/check-5.log | 통과 |
| REQ-06 | `SensitiveRecordMaskingTest.java` | 가리지 않은 예시 검출, logs/red-check.txt, verify-001/check-5.log | 통과 |
| REQ-07 | `SensitiveRecordMaskingTest.java` | 예시 컨트롤러 검출, logs/red-check.txt, verify-001/check-5.log | 통과 |
| REQ-08 | 각 record의 `toString()`만 변경 | csrfToken과 쿠키 값 일치, `FullFlowIntegrationTest`, `AuthControllerTest`, verify-001/check-5.log | 통과 |

## 지적별 처리

- 차단·중요: 없음.
- 개선 1: 재발급의 access 토큰은 새로 내려오는지만 확인했다. JWT 시각이 초 단위라 같은 초에 재발급하면 값이 같을 수 있다(이번 변경 전부터의 동작). refresh·CSRF 토큰은 새 값임을 확인했다.
- 개선 2: red-check.txt 6행의 `]` 누락은 결과를 요약하는 정규식이 첫 `]`에서 끊어서 생겼다. 판정에는 영향이 없다.
- 개선 3: 6자리 숫자가 아닌 OTP 입력값을 아래 남은 위험과 완료 보고에 포함한다.

## 완료 기준별 근거

- AC-01: 통합 테스트 통과, 수정 전 코드에서는 값 14개 누출로 실패(logs/red-check.txt)
- AC-02: 재발급 200·401 확인, 계약 diff 없음(logs/contract-check.txt)
- AC-03: 누락 검사 4건 통과, 수정 전 코드에서는 2건 실패
- AC-04: 백엔드 전체 298건 통과, 실패·건너뜀 0. verify 6개 검사 통과

## 성능 테스트 확인

불필요. DB 쿼리·락·처리 경로가 같고 `toString()`은 웹 로그를 켰을 때만 불린다.

## 발견한 문제

없음.

## 판정과 이유

통과. 모든 요구사항에 구현과 실행 증거가 있고 차단·중요 지적이 없다.

## 확인하지 못한 부분

- 운영 환경에서 로그 수준을 올려 확인하지는 않았다.
- 남은 위험: `OtpService` INFO 로그의 인증번호, 웹 TRACE의 계좌번호·메모·사유, 형식이 틀린 JSON·생년월일·OTP 입력값(웹 DEBUG).
