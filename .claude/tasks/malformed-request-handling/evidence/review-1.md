# 검토 결과

## 검토 범위

커밋 72fae55 이후 1141616까지: main 코드 6개, application.yml, 테스트 3개, API설계·화면플로우차트·개발일지. 기준: BE-02, BE-03, SEC-03, SEC-05, E2E-06.
대상 snapshot: f61bf6ec632a461f93a741beecbabaf36bb9ffedbd44f717674969e477e8d576

## 독립 검증 결과

2026-12-24 결과 리뷰 1회차. 사용량 한도로 한 번 끊겼고, 같은 snapshot으로 같은 verifier가 이어서 마쳤다. verifier 응답 원문:

> ## 결과 리뷰 1회차(1/3)
>
> - 모드 / 작업 ID / snapshot: 결과 / malformed-request-handling / `f61bf6ec…d576` (state.json의 `review_pending`과 checks.json이 일치)
> - **판정: 통과 권고** (차단 0, 중요 0, 개선 5)
> - 적용 기준: BE-02, BE-03, SEC-03, SEC-05, E2E-06
>
> **읽은 자료**
> - 작업 문서: task.md, plan-review.md, progress.md, state.json, checks.json, changes.txt, check-5.log, red-check·contract-check
> - 코드: 변경된 main 코드와 테스트 3개 전체, application.yml
> - 문서: 개발일지, API설계 2.7절과 화면플로우차트 241행(검색), docs/testing의 해당 기준 행
> - 테스트 결과: `MalformedRequestIntegrationTest` XML의 실제 TRACE 로그(195~371행), 전체 XML의 실패·오류·건너뜀 검색(0건)
>
> **확인하지 못한 것**
> - 테스트·diff는 실행하지 않았다. snapshot 해시도 재계산하지 못했다. 그래서 "코드가 바뀌지 않았다"는 전달 내용과 state·git 로그(마지막 커밋이 verify의 HEAD `1141616`)로만 확인했다.
> - Spring·Boot 라이브러리 내부는 소스를 열지 못했다. 아래에서 "지식 기반"이라 적은 부분이다.
> - 커밋별 diff와 커밋마다 빌드되는지는 보지 못했다(커밋 제목만 확인).
> - check-1~4·6 로그는 열지 않고 checks.json의 종료 코드 0만 봤다.
> - contract-check의 덤프 원본은 저장소에 없다. 적힌 두 해시가 같은 것만 확인했다.
> - 사용자 승인의 원문은 보지 못했다.
>
> ### REQ 대조
>
> | REQ | 결과 | 근거 |
> | --- | --- | --- |
> | 01 | 충족 | 본문 9가지가 400 `COMMON_001`. 응답에 `MARK`·`com.jbank`·`java.` 없음을 단언 |
> | 02 | 충족 | 경로, 열거값, 날짜, `Pageable` 목록 6곳의 `sort`. 로그에서 6개 엔티티 모두 처리기 연결 확인 |
> | 03 | 충족 | 실제 포트로 PUT 로그인 → 405, `Allow: POST` |
> | 04 | 충족 | 실제 포트로 6가지 → 415. `Accept`에 JSON이 있고 yaml은 없음. 깨진 형식·없음은 상태·코드만 확인 |
> | 05 | 충족 | 로그 208~269행에 9가지 모두 예외 로그가 있고 입력값 0건. 단위 테스트가 `hasNoCause`와 스택 트레이스 확인 |
> | 06 | 충족 | OTP·메모의 `Resolved`·`Arguments` 로그가 모두 `rejected value [***]`. OTP 안내 문구 유지 단언 |
> | 07 | 충족 | Spring의 처리기 선택기로 3가지 예외가 `handleUnexpected`임을 확인. 변환기 테스트도 타입 정의 오류를 유지 |
> | 08 | 충족 | 전체 테스트 통과. `JacksonConfig`를 불러온 컨트롤러 테스트가 금액 문자열(`"150000.00"` 등) 확인. 계약 해시 동일 |
>
> 수정 전 코드에서는 새 통합 테스트 4건이 모두 실패했다(red-check). checks.json의 백엔드 명령은 실제 `gradlew test spotlessCheck`이고, `:test`는 캐시가 아니라 실행됐다.
>
> ### 요청한 확인 항목
>
> 1. **다른 변환기·경로의 누출: 본문 예외 경로에서는 찾지 못했다.**
>    - 교체한 변환기가 실제로 쓰인 것을 로그로 확인했다.
>    - 기본 JSON 변환기가 목록 뒤에 남을 수 있지만, 앞 변환기가 읽기를 맡아 예외를 내면 다음으로 넘어가지 않는다(지식 기반).
>    - `ProjectingJackson2HttpMessageConverter`는 `@ProjectedPayload` 타입만 읽는데 main에 사용처가 없다.
>    - 빈 본문은 변환기를 거치지 않지만, 로그에 메서드 시그니처만 남는다.
>    - 예외가 아닌 경로에는 메모가 남는다(개선 1).
> 2. **`PropertyReferenceException`의 400: 현재 위험은 낮다.** 요청 처리 코드에 서버가 직접 정한 정렬이 없다(`InterestMaturityJobConfig`의 배치 정렬뿐). 나중에 생기면 숨을 수 있다(개선 2).
> 3. **검증기 교체: 부작용을 찾지 못했다.** 응답은 기본 메시지만 쓰고, 컨트롤러 파라미터에 직접 붙은 제약이 없으며, null 거절 값은 유지된다.
> 4. **거짓 통과 여지: 작다.** 존재 단언이 있고, 수정 전 코드에서 표식 5종과 OTP, 415의 본문 표식이 실제로 검출됐다. 다만 존재 확인이 사례별은 아니다(개선 3).
> 5. **계획 2회차 개선 5건**
>
> | 지적 | 상태 | 근거 |
> | --- | --- | --- |
> | 1 바뀐 커밋 계획 알림 | 기록상 해결 | plan-review.md 169행. 원문은 미확인 |
> | 2 `Accept` 예외 조건 | 해결(테스트) | 테스트 243행 주석과 분리된 단언. REQ-04 문구는 재검증을 피하려 그대로 뒀다고 기록됨 |
> | 3 타입 정의 오류 | 해결 | `ValueFreeJsonMessageConverterTest` 65행 |
> | 4 화면플로우차트 | 해결 | 241행이 `COMMON_009`까지로 바뀜 |
> | 5 리뷰 보존 | 해결 | plan-review.md에 두 회차 원문 보존 |
>
> ### 지적(모두 개선, 완료를 막지 않음)
>
> 1. **SEC-05, 남은 위험 기록 누락.** 검증에 실패한 메모 값이 `Read "application/json" to [TransferRequest[... memo=MARKMEMO...]]` TRACE 로그에 그대로 남는다(XML 366행).
>    - 테스트는 메모를 `Resolved` 줄에서만 보므로 이 사실이 드러나지 않는다.
>    - 예외 로그가 아니어서 REQ-06 위반은 아니다. 이전 작업 `mask-sensitive-dto-logs`도 남은 위험으로 적었다.
>    - 개발일지 10행의 "검증에 실패한 값은 로그에서 `***`"는 모든 로그로 읽힐 수 있다. "남긴 것"에 한 줄 추가를 권한다.
> 2. **BE-02, `GlobalExceptionHandler` 42~46행.** 앞으로 서버가 정한 정렬 필드가 틀려도 400이 되고, 이 처리기는 로그도 남기지 않는다. 주석으로 "클라이언트 `sort`만 해당한다는 전제"를 적어 두면 좋다.
> 3. **SEC-05, 통합 테스트 117~127행.** 존재 확인이 전체 로그 기준이라, 문자열 자리의 객체·깨진 이스케이프·객체가 아닌 본문·잘린 JSON은 개별 로그가 빠져도 통과한다. 이번 실행에서는 모두 찍혔다. `Resolved [` 줄 수를 9로 단언하면 막힌다.
> 4. **SEC-05, `ValueFreeJsonMessageConverter` 67행.** "필드 이름은 코드에 있는 이름"은 모르는 필드를 무시하는 현재 설정(Boot 기본값, 지식 기반)에서만 맞다. `fail-on-unknown-properties`를 켜면 클라이언트가 보낸 필드 이름이 경로에 남는다. 주석에 전제를 적는 것을 권한다.
> 5. **문서 정확도, `JacksonConfig` 24행.** "기본 JSON 변환기 대신 쓴다"는 자동 구성 빈에는 맞지만, Spring 기본 변환기는 목록 뒤에 남을 수 있다(지식 기반). 동작에는 영향이 없다.
>
> ### 적용 제외의 타당성
>
> - 프론트·AI·DevOps·성능, BE-01·04~08, SEC-01·02·04·06~08, E2E-01~05: 타당하다. 변경이 오류 응답과 예외 메시지에 한정된다.
> - 경로·쿼리 값의 로그: 타당하다. XML 286~347행에 실제로 남지만 명세와 개발일지에 공개돼 있고, 인증값·신원정보를 받는 `@RequestParam`은 없다.
> - 406, DB 길이·범위 오류: 개발일지에 남은 과제로 기록돼 있다. `OtpService` 41행의 INFO 인증번호 로그는 task.md에는 있으나 이번 개발일지의 "남긴 것"에는 없다.
>
> ### 관련 파일
>
> - /home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/global/config/ValueFreeJsonMessageConverter.java
> - /home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/global/config/JacksonConfig.java
> - /home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/global/exception/GlobalExceptionHandler.java
> - /home/user/J-Bank/apps/jbank-api/src/test/java/com/jbank/integration/MalformedRequestIntegrationTest.java
> - /home/user/J-Bank/apps/jbank-api/build/test-results/test/TEST-com.jbank.integration.MalformedRequestIntegrationTest.xml
> - /home/user/J-Bank/docs/devlog/2026-12-24_형식오류요청400.md
>
> 코드나 테스트를 고치면 현재 증거는 재사용할 수 없으므로 verify를 다시 실행해야 한다.
>
> **최종 판정: 통과 권고**

## 요구사항별 검증

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `GlobalExceptionHandler.handleMalformedRequest` | `MalformedRequestIntegrationTest` 본문 9종, logs/red-check.txt, verify-001/check-5.log | 통과 |
| REQ-02 | `GlobalExceptionHandler.handleMalformedRequest` | `MalformedRequestIntegrationTest` 경로·쿼리와 목록 API 6곳의 정렬, verify-001/check-5.log | 통과 |
| REQ-03 | `GlobalExceptionHandler.handleMethodNotAllowed`, `ErrorCode` | `MalformedRequestIntegrationTest` 실제 포트 405, verify-001/check-5.log | 통과 |
| REQ-04 | `GlobalExceptionHandler.handleUnsupportedMediaType`, `JsonOnlyBodyConfig`, `application.yml` | `MalformedRequestIntegrationTest` 실제 포트 415 6종, verify-001/check-5.log | 통과 |
| REQ-05 | `ValueFreeJsonMessageConverter`, `JacksonConfig` | `MalformedRequestIntegrationTest` TRACE, `ValueFreeJsonMessageConverterTest`, logs/red-check.txt | 통과 |
| REQ-06 | `ValueFreeValidationConfig` | `MalformedRequestIntegrationTest` OTP·메모 검증 실패, logs/red-check.txt | 통과 |
| REQ-07 | `GlobalExceptionHandler`(읽기 예외만 처리) | `GlobalExceptionHandlerTest`, `ValueFreeJsonMessageConverterTest` 타입 정의 오류 | 통과 |
| REQ-08 | 정상 경로의 변환 규칙 변경 없음 | 백엔드 전체 테스트, logs/contract-check.txt | 통과 |

## 지적별 처리

- 차단·중요: 없음.
- 개선 1: 맞다. 가려지는 것은 예외 로그이고, 웹 TRACE의 본문 로그에는 메모가 남는다. 개발일지의 해당 문장과 "남긴 것"을 고친다. 문서만 바뀌므로 완료 등록 뒤 별도 커밋으로 한다.
- 개선 2·4·5: 주석에 전제를 더하자는 제안이다. 지금 동작에는 영향이 없어 바꾸지 않고 남은 사항으로 보고한다.
- 개선 3: 이번 실행에서 9가지 로그가 모두 찍힌 것을 verifier가 확인했다. 줄 수 단언은 남은 사항으로 보고한다.

## 완료 기준별 근거

- AC-01: 통합 테스트 4건 통과, 수정 전 코드에서는 4건 모두 실패(logs/red-check.txt)
- AC-02: 예외 로그가 찍힌 것과 입력값 0건을 함께 확인, 단위 테스트로 원인 체인 확인
- AC-03: 서버 결함 3종이 500 처리기로 연결됨
- AC-04: 백엔드 전체 311건 통과, 실패·건너뜀 0. verify 6개 검사 통과. 계약 diff 없음(logs/contract-check.txt)

## 성능 테스트 확인

불필요. DB 쿼리·락이 같고, 추가된 처리는 읽기나 검증에 실패했을 때만 실행된다.

## 발견한 문제

동작 결함 없음. 개발일지 문구 한 곳이 실제보다 넓게 읽힌다(개선 1).

## 판정과 이유

통과. 모든 요구사항에 구현과 실행 증거가 있고 차단·중요 지적이 없다.

## 확인하지 못한 부분

- 운영 환경에서 로그 수준을 올려 확인하지는 않았다.
- 남은 위험: 경로·쿼리의 틀린 값(웹 DEBUG), 메모·계좌번호(웹 TRACE 본문 로그), `OtpService` INFO 로그의 인증번호, 406 대신 401, 길이·범위 초과의 DB 오류 500.
