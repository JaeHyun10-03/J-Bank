# 작업 명세

## 요구사항 구체화

명세 상태: 확정
원문 요청: 이 작업을 여기에서 진행해 주세요: “형식 오류 요청을 400으로 처리하고 입력값 로그 차단”
작업 카드의 내용: 형식이 틀린 JSON 요청이 500 `COMMON_006`으로 나가는 문제를 400 `COMMON_001`로 고치는 것을 검토하고, 웹 로그 DEBUG·TRACE에서 Jackson 예외 메시지에 든 입력값이 남지 않게 한다. 같은 성격의 검증 실패(OTP `@Pattern`)도 검토한다.
완료 조건: 형식이 틀린 요청이 400을 반환하고, 웹 로그 TRACE에서 그 입력값이 로그에 없다. 예외 로그가 실제로 찍혔는지도 함께 확인한다.
요청 해석: 클라이언트가 형식을 틀린 요청은 4xx로 답하고, 요청 본문의 입력값이 예외 로그로 남지 않게 한다. 어느 필드·위치가 틀렸는지는 로그에 남겨 조사할 수 있게 한다.
조사한 사실:
- 재현(2026-12-24, 저장소 밖 복사본, `org.springframework.web=TRACE`, 더미 값). 아래는 모두 500 `COMMON_006_INTERNAL_ERROR`다: 틀린 날짜, 없는 열거값, 따옴표 없는 값, 문자열 자리의 객체, 깨진 이스케이프, 본문이 객체가 아님, 빈 본문, 잘린 JSON, 숫자가 아닌 금액, 숫자가 아닌 경로 값, 없는 쿼리 열거값, 지원하지 않는 메서드, 지원하지 않는 Content-Type.
- 원인: `GlobalExceptionHandler`에 전용 처리기가 없어 `Exception` 처리기로 떨어진다. 검증 실패(`MethodArgumentNotValidException`)와 필수 헤더 누락은 이미 400이다.
- 본문 입력값 누출: `HandlerMethod`(DEBUG "Could not resolve parameter", TRACE "Arguments")와 `ExceptionHandlerExceptionResolver`(DEBUG "Resolved")가 예외 메시지를 남긴다. 날짜·열거값·금액·따옴표 없는 값·객체가 아닌 본문의 값이 들어간다. 따옴표를 빠뜨리면 비밀번호·실명번호도 남는다.
- 검증 실패 누출: 6자리 숫자가 아닌 OTP가 `rejected value [...]`로 남는다(실행으로 확인).
- 해법 시험(같은 복사본): JSON 변환기에서 읽기 예외를 값이 없는 메시지(원인 종류·필드 경로·줄·칸)로 바꾸고, MVC 검증기의 거절 값을 `***`로 바꾸면 본문 입력값이 로그에 0건이다. 컨트롤러 테스트·전체 흐름 테스트도 통과한다. Jackson 예외를 원인(cause)으로 달지 않아 스택 트레이스로도 새지 않는다.
- 경로·쿼리의 틀린 값은 예외 로그에 남는다. 요청 주소에 이미 드러나는 값이고, 인증값·신원정보를 받는 경로·쿼리 파라미터는 없다.
- 추가 확인(2026-12-24, 복사본의 실제 Tomcat 포트와 MockMvc):
  - 없는 정렬 필드(`sort`)는 `Pageable` 목록 API 6곳 모두 `PropertyReferenceException`으로 500이다(함수식·중첩 이름·`["string"]` 포함). `page`·`size`의 틀린 값은 기본값으로 바뀌어 200이다.
  - `application/yaml` 본문은 415가 아니라 YAML로 해석되고, 틀린 값이 로그에 남는다. springdoc이 끌어온 YAML 모듈 때문에 변환기가 자동 등록된 결과이고, 계약에는 `application/json`만 있다. 변환기를 빼면 415용 예외가 된다.
  - multipart는 boundary가 없으면 `MultipartException`으로 500이다. 파일 업로드 API가 없어 `spring.servlet.multipart.enabled=false`로 끄면 415용 예외가 된다.
  - XML·폼·CBOR·형식이 깨진 Content-Type·Content-Type 없음은 모두 `HttpMediaTypeNotSupportedException`이다. 지원하지 않는 Accept는 이 예외 처리기로 오지 않고 컨테이너 오류 경로로 가서 401이 나간다.
- 공통 오류 코드(API설계 2.7절)에 405·415용 코드는 없다. 프론트는 `COMMON_001`을 "입력값을 다시 확인해주세요."로 보여준다(`apps/frontend/lib/domain-error-map.ts`).
질문하지 않은 이유: 400 `COMMON_001`은 API설계의 "요청 필드 형식 또는 필수값 검증 실패" 정의와 같아 묻지 않았다. 응답 메시지는 입력값·내부 타입을 넣지 않고 기존 공통 문구를 쓴다.

| 질문 ID | 결정 사항과 영향 | 사용자 답변·근거 | 상태 |
| --- | --- | --- | --- |
| Q-01 | 500을 4xx로 고칠 범위: 본문+경로·쿼리 / 405·415까지(오류 코드 추가) | 2026-12-24 사용자: 405·415까지 | 해결 |
| Q-02 | 커밋 계획(거절 값 가림을 모든 API에 적용하는 것 포함) | 2026-12-24 사용자: 승인, 구현 진행 | 해결 |

답변 후 재점검: 새 코드는 비어 있는 번호 `COMMON_008`(405)·`COMMON_009`(415)를 쓴다. 참고 브랜치 `claude/brave-noether-qv7pgm`은 `ErrorCode`의 다른 줄(ACC_013)만 더해 겹치지 않는다. 405·415는 화면에서 나올 수 없는 호출 실수라 프론트 문구 표에는 넣지 않는다.

## 목표

형식이 틀린 요청이 원인에 맞는 4xx로 답하고, 요청 본문의 입력값이 예외 로그에 남지 않는다.

## 범위

- `GlobalExceptionHandler`·`ErrorCode`: 읽을 수 없는 본문과 경로·쿼리 타입 오류 400, 메서드 405, Content-Type 415
- JSON 변환기: 읽기 예외에서 입력값 제거
- 계약에 없는 본문 형식 해석 끄기: YAML 변환기 제거, `application.yml`의 multipart 해석 끄기
- MVC 검증기: 검증 실패의 거절 값 가림
- API설계 2.7절 공통 오류 코드 표
- 단위·통합 테스트

## 요구사항

| ID | 조건·입력 | 기대 동작·실패 조건 |
| --- | --- | --- |
| REQ-01 | 요청 본문을 읽을 수 없음: 틀린 날짜, 없는 열거값, 숫자가 아닌 금액, 따옴표 없는 값, 문자열 자리의 객체, 깨진 이스케이프, 객체가 아닌 본문, 빈 본문, 잘린 JSON | 400 `COMMON_001_VALIDATION_FAILED`. 응답에 입력값·내부 타입 이름이 없다 |
| REQ-02 | 경로·쿼리 값의 타입이 틀림(숫자가 아닌 계좌 ID, 없는 거래 유형, 틀린 날짜)이나 없는 정렬 필드(`Pageable` 목록 API 전체) | 400 `COMMON_001_VALIDATION_FAILED`. 응답에 입력값이 없다 |
| REQ-03 | 경로는 있으나 지원하지 않는 HTTP 메서드 | 405 `COMMON_008_METHOD_NOT_ALLOWED`, `Allow` 헤더에 지원 메서드 |
| REQ-04 | 지원하지 않는 Content-Type(text/plain, YAML, multipart는 boundary가 없는 경우 포함, 깨진 형식, 없음) | 415 `COMMON_009_UNSUPPORTED_MEDIA_TYPE`, `Accept` 헤더에 지원 형식 |
| REQ-05 | 웹 로그 TRACE에서 REQ-01의 요청 | 예외 로그가 찍히고 필드 경로와 줄·칸이 있다(파서가 필드를 모르면 위치만). 입력값은 없다. 예외의 원인 체인에도 입력값이 없다 |
| REQ-06 | 웹 로그 TRACE에서 검증 실패(6자리 숫자가 아닌 OTP, 200자를 넘는 이체 메모) | 400과 기존 안내 문구는 그대로다. 예외 로그가 찍히고 거절 값은 `***`다 |
| REQ-07 | 그 밖의 예외(서버 결함, JSON 타입 정의 오류 포함) | 지금처럼 500 `COMMON_006`. 4xx로 바뀌지 않는다 |
| REQ-08 | 정상 요청 | 요청·응답 JSON(금액 문자열 직렬화 포함)과 OpenAPI 계약이 지금과 같다 |

## 완료 기준

- AC-01(REQ-01~04): 실제 필터·컨트롤러를 거친 통합 테스트에서 상태·코드·헤더 확인. 수정 전 코드에서는 실패한다.
- AC-02(REQ-05·06): TRACE 통합 테스트가 예외 로그의 존재와 입력값 0건을 함께 확인. 수정 전 코드에서는 실패한다. 단위 테스트가 원인 체인을 확인한다.
- AC-03(REQ-07): 단위 테스트로 일반 예외와 JSON 타입 정의 오류가 500으로 남는지 확인.
- AC-04(REQ-08): 백엔드 전체 테스트 통과, OpenAPI 덤프와 계약 파일의 diff 없음.
- 하네스 verify 통과.

## 하지 않을 일

- 경로·쿼리의 틀린 값을 로그에서 가리기: 요청 주소에 이미 드러나고, 인증값·신원정보를 받는 경로·쿼리 파라미터가 없다.
- 406(지원하지 않는 Accept): 500이 아니라 401로 나가는 별개 문제라 남은 과제로 기록한다.
- 길이·범위 초과(긴 `Idempotency-Key`·로그인 아이디, 큰 금액)로 DB에서 나는 오류: 형식이 아니라 검증 규칙의 문제라 남은 과제로 기록한다.
- 응답에 틀린 필드 이름을 알려주는 기능, 프론트 문구 변경
- 로그 수준 설정·Loki 수집 규칙 변경, `OtpService`의 INFO 로그(이전 작업에서 참고 브랜치에 맡기기로 결정)

## 커밋 계획

1. `fix(api)`: 형식이 틀린 본문·경로·쿼리·정렬 요청을 400으로 처리(처리기)
2. `fix(api)`: 지원하지 않는 메서드·Content-Type을 405·415로 처리(오류 코드, 처리기, API설계 표)
3. `fix(api)`: 계약에 없는 YAML·multipart 본문 해석 끄기(변환기 목록, application.yml)
4. `fix(security)`: JSON 읽기 예외에서 입력값 제거(변환기)
5. `fix(security)`: 검증 실패의 거절 값 가림(MVC 검증기)
6. `test(security)`: 형식 오류 응답과 로그 단위·통합 테스트
7. `docs(devlog)`: 개발일지
8. `chore(harness)`: 작업 기록

승인받은 1번을 400, 405·415, 본문 해석 끄기로 나눴다(논리적 변경이 다름. 마지막은 계획 검증에서 찾은 415 누락의 원인 수정). 테스트는 6번에 모은다(버그 수정과 테스트를 같은 커밋에 넣지 않는 규칙).

## 적용 영역과 상세 기준

- 프론트: 해당 없음(화면 변경 없음). 400 문구는 이미 있다.
- 백엔드·데이터: 적용(오류 계약).
- AI: 해당 없음(제품에 AI 기능 없음).
- DevOps: 해당 없음(빌드·배포·로그 수집 설정 변경 없음. `application.yml`은 앱의 요청 해석 설정만 바뀌고 415 테스트로 확인).
- 보안: 적용(로그의 비밀·개인정보, 깨진 입력).
- 성능: 해당 없음(아래 참고).
- 전체 흐름: 적용(회귀).

| 기준 ID | 완료 기준·시나리오 | 기대 결과·수치 목표 | 실행 명령 | 시점 | 증거 위치 |
| --- | --- | --- | --- | --- | --- |
| BE-02 | AC-01·03·04: 오류 상태·코드·헤더, 계약 유지 | REQ-01~04·07 기대값, 계약 diff 없음 | verify(백엔드), `diff contracts/openapi/openapi.yaml <덤프>` | 구현 후 | verify 증거, logs/contract-check.txt |
| BE-03 | AC-01·02: PostgreSQL·Redis 컨테이너로 실행 | 통합 테스트 통과 | verify(백엔드) | 구현 후 | verify 증거 |
| SEC-03 | AC-01: 깨진 입력이 안전하게 거절됨 | 4xx, 500 없음, 입력값 반사 없음 | verify(백엔드) | 구현 후 | verify 증거 |
| SEC-05 | AC-02: 로그의 비밀·개인정보 | 입력값 0건 | verify(백엔드), 수정 전 코드에서 실패 확인 | 구현 후 | verify 증거, logs/red-check.txt |
| E2E-06 | AC-01·02·04: 버그 재현과 핵심 흐름 | 수정 전 실패·수정 후 통과, `FullFlowIntegrationTest` 통과 | verify(백엔드) | 구현 후 | verify 증거, logs/red-check.txt |
| BE-01·04~08 | 해당 없음: 업무 규칙·동시성·마이그레이션·외부 연동·비동기·권한 변경 없음 | - | - | - | - |
| SEC-01·02·04·06~08 | 해당 없음: 인증·권한·쿠키·CSRF·의존성·전송·남용 제한 변경 없음 | - | - | - | - |
| E2E-01~05 | 해당 없음: 화면·사용자 흐름 변경 없음 | - | - | - | - |

## 일반 테스트 방법

| 완료 기준 | 시나리오·예상 결과 | 테스트 명령·근거 위치 | 실행 시점 |
| --- | --- | --- | --- |
| AC-01 | `MalformedRequestIntegrationTest`(TRACE, PostgreSQL·Redis): REQ-01의 9가지 본문 → 400 `COMMON_001`, 숫자가 아닌 계좌 ID·없는 거래 유형·틀린 날짜 쿼리·`Pageable` 목록 API 6곳의 없는 정렬 필드 → 400 `COMMON_001`, PUT 로그인 → 405 `COMMON_008`+`Allow: POST`, 로그인에 text/plain·YAML·multipart(boundary 있음·없음)·깨진 형식·Content-Type 없음 → 415 `COMMON_009`, `Accept`에 application/json(형식이 깨져 Spring이 지원 형식을 알려주지 않는 경우는 상태·코드만 확인). multipart는 MockMvc가 Tomcat의 해석을 거치지 않으므로 실제 포트로 보낸다. 응답 본문에 입력값·`com.jbank`·`java.` 없음 | verify(백엔드) | 구현 후 |
| AC-02 | 같은 클래스: 사례마다 구분되는 표식 값을 넣고 `Resolved [...HttpMessageNotReadableException`·`MethodArgumentNotValidException`·`Could not resolve parameter`·`Arguments: [` 로그가 있음, 표식 0건, 필드 이름(birthDate 등)과 줄·칸 있음, OTP·메모는 `rejected value [***]`. 존재와 누출을 모아서 보고. 로그가 JSON이라 표식에는 이스케이프되는 문자를 쓰지 않음 | verify(백엔드) | 구현 후 |
| AC-02 | 변환기 단위 테스트: 틀린 날짜·따옴표 없는 값에서 예외 메시지와 원인 체인에 입력값 없음, 필드 경로·위치 있음, 배열·중첩 경로 표시 | verify(백엔드) | 구현 후 |
| AC-03 | `GlobalExceptionHandlerTest`: 일반 예외·`HttpMessageConversionException`(타입 정의 오류)은 500 | verify(백엔드) | 구현 후 |
| AC-01·02 | 통합 테스트를 수정 전 코드에 적용하면 실패. 새 타입을 참조하지 않아 컴파일되고, 누출된 표식 이름을 남김 | logs/red-check.txt | 구현 후 |
| AC-04 | 백엔드 전체 테스트, OpenAPI 덤프 diff(저장소 밖 복사본) | verify(백엔드), logs/contract-check.txt | 구현 후 |

동시 요청은 해당 없음(공유 상태 변경 없음). 권한 변경도 없다.

## 성능 테스트

- 필요 여부와 이유: 불필요. 정상 요청의 처리 경로는 같고, 추가 처리는 형식이 틀린 요청의 예외 경로에서만 한다. DB 쿼리·락 변경도 없다.

## 추가 맥락

- 이전 작업 `mask-sensitive-dto-logs`(같은 브랜치)의 남은 위험 중 형식 오류 입력값 항목을 해결한다.
- 남는 것: 경로·쿼리의 틀린 값(웹 DEBUG), 406 대신 401이 나가는 문제, 길이·범위 초과의 DB 오류, `OtpService` INFO 로그의 인증번호.
