# 계획 리뷰

하네스는 줄 맨 앞의 `대상 계획 지문`·`최종 판정`을 한 번만 읽는다. 지난 회차는 회차 이름을 앞에 붙인다.

## 1회차 (2026-12-24)

(1회차) 대상 계획 지문: 3e2d5c5e61789b989df0b5f1b5b60b350ff9d224dce3305c9f6f82392377e962
(1회차) 최종 판정: 수정 필요

### verifier 응답 원문

> ## 계획 리뷰 1회차 결과
>
> **판정: 수정 필요** (차단 0, 중요 3, 개선 4)
>
> - 모드 / 작업 ID: 계획 리뷰 1회차 / malformed-request-handling
> - 대상: 현재 task.md(명세 상태 "확정", REQ-01~08, AC-01~04). 별도 snapshot 없음
> - 읽은 자료
>   - task.md, progress.md, docs/testing-policy.md, docs/testing/{backend,security,e2e}.md, API설계 2.2(일부)~2.8절
>   - GlobalExceptionHandler, ErrorCode, JacksonConfig, SecurityConfig, CsrfDoubleSubmitFilter, application.yml, checks.json, build.gradle.kts(검색), 기존 테스트 2개
>   - 컨트롤러와 요청 DTO는 애너테이션·시그니처만 검색
> - 적용 기준: BE-02, BE-03, SEC-03, SEC-05, E2E-06
> - 확인하지 못한 범위
>   - 메인의 재현 13건과 해법 시험(저장소 밖)
>   - 라이브러리 jar 내부. 중요 2·3의 프레임워크 동작은 제 지식에 근거하며 실행으로 확인하지 않았다.
>   - 작업 카드의 원본, 사용자 답변의 진위
>
> ## 중요 지적
>
> **중요 1. 없는 정렬 필드(`sort`)가 500으로 남고, 계획에 언급이 없다** (BE-02, E2E-06)
> - 위치: task.md 10~17행(조사한 사실), REQ-02(44행), REQ-07(49행), "하지 않을 일"
> - 근거
>   - `/home/user/J-Bank/.claude/tasks/openapi-description/logs/prod-check.md:36`에 운영에서 `GET /api/v1/products?...sort=["string"]`이 500 `COMMON_006`이었다고 적혀 있다. "잘못된 JSON 본문 500과 같은 종류라 후속 작업으로 함께 분리했다"고도 적혀 있다.
>   - `ProductController.list(Pageable)`의 `sort`는 `findByStatus(status, pageable)`까지 간다. 이때 나는 예외는 `PropertyReferenceException`으로 예상된다. 타입 변환 오류가 아니라서 REQ-02의 처리기에 걸리지 않는다.
> - 영향
>   - 로그인 없이 부를 수 있는 공개 API(`/api/v1/products`)를 포함해 `Pageable` 목록 API들이 클라이언트 입력 오류에 500을 준다.
>   - 계획대로면 REQ-07 "그 밖의 예외는 500"이 이 결함을 명세로 굳힌다.
>   - Q-01은 "본문+경로·쿼리"를 4xx로 고친다고 했으므로 쿼리 오류인 `sort`도 범위에 든다.
> - 필요한 수정
>   - REQ-02에 "없는 정렬 필드 → 400 `COMMON_001`"을 넣고, 통합 테스트에 `GET /api/v1/products?sort=없는필드`를 추가한다.
>   - 제외하려면 사용자 확인을 받아 "하지 않을 일"에 이유를 적는다.
>
> **중요 2. 읽기 예외의 값 제거가 JSON 변환기에만 걸려 YAML 본문이 빠질 수 있다** (SEC-05, REQ-05)
> - 위치: task.md 34행, 71행
> - 근거
>   - gradle 캐시에 `jackson-dataformat-yaml-2.21.4`와 `spring-web-6.2.19`가 있다. YAML 모듈은 springdoc(swagger-core)이 끌어오는 것으로 보인다.
>   - Spring 6.2는 이 모듈이 클래스패스에 있으면 YAML 변환기를 기본 등록하는 것으로 안다.
>   - 컨트롤러에 `consumes` 제한이 없다.
> - 영향
>   - 맞다면 `Content-Type: application/yaml`인 틀린 본문은 415가 아니라 YAML 변환기로 간다. 값이 든 Jackson 예외 메시지가 웹 DEBUG·TRACE에 그대로 남아 "요청 본문의 입력값이 예외 로그에 남지 않는다"(29행)를 어긴다.
>   - 웹 로그 기본 수준에서는 드러나지 않는다.
> - 필요한 수정
>   - 먼저 복사본에서 `application/yaml`로 틀린 날짜를 보내 확인한다.
>   - 재현되면 YAML 변환기를 빼서 415가 되게 하거나 같은 값 제거를 적용하고, 테스트 사례를 넣는다.
>   - 재현되지 않으면 그 사실을 "조사한 사실"에 적는다.
>
> **중요 3. `multipart/*` Content-Type이 415가 아니라 500으로 남을 수 있다** (BE-02, SEC-03, REQ-04)
> - 위치: REQ-04(46행), AC-01 시나리오(104행, `text/plain`만 시험)
> - 근거
>   - application.yml에 multipart를 끄는 설정이 없다.
>   - boundary가 없거나 깨진 `multipart/form-data`는 컨트롤러 매핑 전에 `MultipartException`이 나는 것으로 안다. 현재 처리기에서는 `Exception` 처리기로 가서 500이 된다. 크기 초과(`MaxUploadSizeExceededException`)도 같은 계열이다.
> - 영향: REQ-04는 "지원하지 않는 Content-Type → 415"를 예외 없이 약속하지만, 이 앱이 지원하지 않는 multipart가 500이 된다.
> - 필요한 수정
>   - 실제 서버에서 확인한다. MockMvc는 Tomcat의 multipart 해석을 거치지 않아 재현되지 않을 것이다.
>   - 재현되면 `spring.servlet.multipart.enabled=false`로 415가 되게 하거나 `MultipartException`을 4xx로 처리한다. 테스트는 실제 포트(RANDOM_PORT) 또는 처리기 단위 테스트로 한다.
>
> ## 개선 제안 (완료를 막지 않음)
>
> 1. **길이·범위 초과:** `Idempotency-Key`는 DB가 `VARCHAR(64)`, `loginId`는 `VARCHAR(50)`, 금액은 `NUMERIC(19,2)`인데 `loginId`와 금액 DTO에는 상한 검증이 없고, 키도 컨트롤러에 길이 제한이 없다. 초과 값은 DB 오류로 500이 될 수 있다. 형식 오류와 성격이 달라 제외해도 타당하지만 "하지 않을 일"에 적는 편이 좋다.
> 2. **REQ-02의 날짜 쿼리:** `from`·`to`(`@DateTimeFormat`)도 같은 예외 경로로 보인다. 사례 1개를 더하면 범위가 분명해진다.
> 3. **REQ-06의 범위:** 거절 값 가림은 모든 API에 적용되는데 테스트는 OTP뿐이다. 다른 DTO 1개(예: 200자 초과 `memo`)를 더하면 전체 적용을 확인할 수 있다.
> 4. **1번 커밋 분리:** 승인받은 1번을 둘로 나눈 것은 Atomic Commit 규칙에 맞고 77행에 공개돼 있다. 사용자에게 한 줄로 알리면 충분하다.
>
> ## 요구사항·답변 대조
>
> | 항목 | 결과 |
> | --- | --- |
> | 원문·완료 조건 → REQ | 본문 400, TRACE 입력값 0건, 예외 로그 존재 확인, OTP `@Pattern`이 REQ-01·05·06에 반영됨 |
> | Q-01(405·415까지) | REQ-03·04에 반영됨. 쿼리 범위에서 `sort`가 빠짐(중요 1) |
> | Q-02(모든 API에 가림) | 범위(35행)와 커밋 4에 반영됨 |
> | 400 `COMMON_001`을 묻지 않은 이유 | 타당. API설계 2.7절 정의, 프론트 문구와 일치 |
> | `COMMON_008`·`009` | ErrorCode와 2.7절에서 비어 있는 번호임을 확인 |
> | REQ → AC → 테스트 연결 | REQ-01~08 모두 연결됨 |
> | PUT 로그인 → 405 시험 | 타당. `/api/v1/auth/login`은 공개 경로이고 CSRF 예외라 컨트롤러 단계까지 간다 |
> | checks.json | 백엔드 `test spotlessCheck` 등 실제 앱 검사임 |
>
> ## 제외 항목의 타당성
>
> - 경로·쿼리 값의 로그 가림: 타당. 인증값·신원정보를 받는 경로·쿼리 파라미터를 찾지 못했다(`actorId`, `customerId` 등 식별자만 있음).
> - 406: 이번 요청의 범위 밖이라 제외 가능하다. 500이 아닌지는 확인하지 못했다.
> - 프론트·AI·DevOps·성능: 타당. 단, 중요 3을 설정으로 고치면 application.yml 변경을 범위에 적어야 한다.
> - BE-01·04~08, SEC-01·02·04·06~08, E2E-01~05: 타당.
> - `OtpService.java:41`의 INFO 인증번호 로그: 남은 위험으로 공개돼 있다. 이전 작업의 결정이라 이번 지적에서 뺐다.
>
> ## 이전 지적
>
> 최초 회차라 없음.
>
> ## 재리뷰 전 필요한 것
>
> `sort`, `application/yaml`, boundary 없는 multipart를 복사본에서 실행한 결과를 "조사한 사실"에 적고, 재현된 것을 REQ와 테스트에 반영한다. 나머지 구조는 그대로 써도 된다.
>
> **최종 판정: 수정 필요**

### 메인 처리

- 중요 1~3: 저장소 밖 복사본(정렬은 MockMvc, YAML·multipart는 실제 Tomcat 포트)에서 모두 재현했다. REQ-02·04, 범위, 커밋, 테스트에 반영했다.
- 개선 1~4: 제외 항목 기록, 날짜 쿼리·메모 사례 추가, 커밋 분리 설명 갱신.

## 2회차 (2026-12-24)

대상 계획 지문: 80d88710ac50930801d69d5ebb5e83868c43a4c0852238e4f33da5dc97ff3027
최종 판정: 통과 권고

### verifier 응답 원문

> **모드 / 대상**: 계획 리뷰 2회차(재리뷰 1/2) / malformed-request-handling / state.json의 plan_snapshot `80d88710…3027`(스냅샷 계산은 재확인하지 못함)
>
> **판정: 통과 권고.** 차단·중요 지적 없음, 개선 5건.
>
> **읽은 자료**
> - task.md, progress.md, state.json, checks.json, docs/testing-policy.md
> - docs/testing의 backend.md·security.md·e2e.md 중 BE-02, BE-03, SEC-03, SEC-05, E2E-06 항목
> - `GlobalExceptionHandler`, `ErrorCode`, 컨트롤러·리포지토리의 `Pageable`·파라미터 선언(검색), application.yml, build.gradle.kts, API설계 2.7절, 화면플로우차트 문서(검색)
>
> **확인하지 못한 범위**
> - 복사본에서 한 재현과 해법 시험의 로그가 저장소에 없다. 500 재현, YAML 누출, multipart를 끈 뒤의 415는 task.md의 기술로만 확인했다. 구현 후 red-check와 verify 증거로 확인해야 한다.
> - Q-01·Q-02 답변은 task.md 기록만 보았고 대화 원문은 보지 못했다.
>
> **이전 지적**
>
> | 지적 | 상태 | 근거 |
> | --- | --- | --- |
> | 중요 1 정렬 필드 | 해결(계획) | REQ-02, AC-01 시나리오, 커밋 1에 반영. 코드의 `Pageable` 컨트롤러도 6곳이다(고객 계좌, 고객 계약, 상품, 감사 로그, 의심 거래, 거래 내역) |
> | 중요 2 YAML | 해결(계획) | 범위, REQ-04, 테스트, 커밋 3에 반영. 계약 파일에 YAML 미디어 타입이 없다 |
> | 중요 3 multipart | 해결(계획) | main 코드 검색에서 `MultipartFile`·`@RequestPart` 사용이 없다. 실제 포트 테스트가 명시됐다 |
> | 개선 1 길이·범위 | 해결 | "하지 않을 일"과 "남는 것"에 기록 |
> | 개선 2 날짜 쿼리 | 해결 | REQ-02와 시나리오에 포함 |
> | 개선 3 다른 DTO | 해결 | REQ-06에 200자 초과 메모 추가. `TransferRequest.memo`의 `@Size(max = 200)`과 일치 |
> | 개선 4 커밋 분리 | 해결 | 분리 이유 기록. 남은 승인 문제는 아래 1번 |
>
> **REQ-테스트 연결**: REQ-01~08이 모두 AC와 시나리오에 연결된다. checks.json의 백엔드 명령은 실제 `gradlew test spotlessCheck`다.
>
> **새 지적(모두 개선, 완료를 막지 않음)**
> 1. **커밋 계획 승인(commits.md)**: Q-02의 승인 뒤에 커밋 1번이 셋으로 나뉘고 YAML·multipart 끄기가 추가됐다. 결과(415)는 Q-01 범위 안이지만, 바뀐 계획을 사용자에게 알린 기록이 없다. start 전에 바뀐 커밋 목록과 두 설정 변경을 알리고 그 사실을 기록할 것.
> 2. **REQ-04 문구**: REQ-04는 깨진 형식에도 `Accept` 헤더를 요구하는데, AC-01 시나리오는 지원 형식을 모르는 경우 상태·코드만 확인한다. 같은 예외 조건을 REQ-04에도 적을 것.
> 3. **AC-03 / REQ-07**: 타입 정의 오류 테스트가 처리기에 예외를 직접 넣는 방식이다. 새 변환기가 이 오류를 읽기 예외로 바꾸면 400이 되어도 잡지 못한다. 변환기 단위 테스트에 "타입 정의 오류는 `HttpMessageConversionException` 그대로"를 추가할 것.
> 4. **문서 불일치**: `docs/04_J-Bank_화면플로우차트.md` 241행이 공통 코드를 `COMMON_001`~`COMMON_007`로 적는다. 008·009를 추가하면 어긋나므로 커밋 2에서 함께 고치거나 제외 이유를 남길 것.
> 5. **리뷰 보존(testing-policy.md)**: 이 작업 폴더에 plan-review.md가 없다. 1회차 원문과 처리 근거, 이번 회차 응답을 저장할 것. 다른 작업 폴더에는 있다.
>
> **적용 제외의 타당성**
> - 프론트·AI·성능 제외, 406과 DB 길이·범위 오류 제외: 이유가 타당하고 남은 과제로 기록됐다.
> - DevOps 제외: application.yml 변경이 앱의 요청 해석에 한정되고 415 테스트로 확인하므로 타당하다.
> - 경로·쿼리 값의 로그 제외: 검색한 파라미터는 계좌·고객·거래 ID, 상품 코드, 필터, `actorId`, 날짜이고, 인증값·신원정보를 받는 것은 없다.
>
> **관련 파일**
> - /home/user/J-Bank/.claude/tasks/malformed-request-handling/task.md
> - /home/user/J-Bank/apps/jbank-api/src/main/java/com/jbank/global/exception/GlobalExceptionHandler.java
> - /home/user/J-Bank/docs/04_J-Bank_화면플로우차트.md
>
> 테스트는 실행하지 않았고 읽기로만 확인했다.
>
> **최종 판정: 통과 권고**

### 메인 처리

task.md를 바꾸면 검증을 다시 받아야 하므로 아래는 구현과 기록에서 반영한다.

- 개선 1: 바뀐 커밋 계획과 YAML·multipart 끄기를 사용자에게 알렸고 2026-12-24 "승인, 구현 진행"을 받았다.
- 개선 2: `Accept` 헤더는 Spring이 지원 형식을 알려주는 경우에만 확인한다.
- 개선 3: 변환기 단위 테스트에 타입 정의 오류가 `HttpMessageConversionException` 그대로인지 확인하는 사례를 더한다.
- 개선 4: 커밋 2에서 화면플로우차트 문서의 공통 코드 범위를 함께 고친다.
- 개선 5: 이 파일로 해결.
