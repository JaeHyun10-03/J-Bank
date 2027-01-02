# J-Bank 코어시스템 API 상세 설계

## 버전 이력

| 버전 | 일자 | 변경 내용 |
|---|---|---|
| v1.0 | 2026-07-21 | 최초 작성 - 요구사항명세서 6절 API 개요를 전체 엔드포인트 단위로 상세화, 인증/상품/운영자 조회 엔드포인트 신규 추가 |
| v1.1 | 2026-07-26 | 토큰 발급 방식을 응답 본문에서 Set-Cookie 헤더로 전환(API-011, API-014, API-015). 2.2절 인증 규칙 재작성, 2.8절 상태 변경 요청 위조 방지 규칙 신설, 공통 에러코드에 COMMON_007 추가 |
| v1.2 | 2026-12-24 | 운영자 로그인·로그아웃(API-023·024)과 운영자 쿠키 추가, API-013 권한을 본인으로 정정, ACC_013 추가, API-008의 202 응답을 실제 구현에 맞추고 `demoOtpCode` 추가 |
| v1.3 | 2026-12-24 | 인증·갱신 토큰에 종류 표시를 넣고 용도가 맞을 때만 받도록 2.2절과 API-014 보정 |
| v1.4 | 2026-12-24 | 가입 휴대폰 인증(API-025·026), 예금주·최근 계좌 조회(API-027·028), 예약·자동이체(API-029~032) 추가. API-001에 `phoneVerificationId` 필수, API-010 응답 확장과 최신순 고정, `Idempotency-Key`를 UUID로 제한, COMMON_008·009와 ACC_014 추가 |
| v1.5 | 2027-01-01 | 운영자 역할과 API-033~041 추가. API-004는 해제를 직접 하지 못하고(ACC_015), API-016은 정지된 계좌의 이체를 취소한다. API-020·022는 쪽 번호 대신 커서를 쓰고 기간 조건을 받는다(기존 응답과 호환되지 않음) |
| v1.6 | 2027-01-01 | 배치 현황·원장 대사·서버 로그(API-042~044) 추가, API-021 구현, API-036에 경고 추가. 모든 응답에 `X-Request-Id`를 주고, 인증 중 서버 오류는 401이 아니라 500(COMMON_006)으로 답한다 |
| v1.7 | 2027-01-02 | 일마감(API-045) 추가, API-036에 일마감 상태, API-043에 은행 쪽 검사 추가. 거래 종류에 `SUBSCRIPTION`을 더하고 고객의 출금 조건이 가입을 함께 준다 |
| v1.8 | 2027-01-02 | 중도해지 예상·실행(API-046·047), 받지 못한 돈 받기·목록(API-048·049) 추가. API-012에 `Idempotency-Key` 필수, API-018에 세율과 중도해지 금리표, API-019에 받을 금액과 지급 내역 추가 |

## 관련 문서

- J-Bank_요구사항명세서.md
- J-Bank_ERD.md
- J-Bank_인프라아키텍처.md
- J-Bank_프론트엔드기술스택.md
- J-Bank_구현계획.md

---

## 1. 문서 개요

요구사항명세서 6절은 기능과 엔드포인트를 1대1로 매핑한 개요 수준의 표였다. 이 문서는 그 표를 실제 구현 가능한 수준까지 내려서, 각 엔드포인트의 요청/응답 스키마, HTTP 상태코드, 도메인 에러코드, 인증 요건을 정의한다.

상세 설계 과정에서 개요 단계에 없던 엔드포인트 몇 개가 추가로 필요하다는 것이 드러났다. 토큰 재발급과 로그아웃, 2차 인증 검증, 계좌 목록 조회, 상품 목록 조회, 운영자용 조회 API가 그것이다. 이 엔드포인트들은 API-014부터 새 번호를 부여했고, 요구사항명세서 6절에도 동일하게 반영해 두 문서가 어긋나지 않도록 했다.

v1.1에서는 인증 방식을 보정했다. v1.0은 토큰을 응답 본문에 JSON으로 내려주고 클라이언트가 저장 위치를 결정하도록 설계했는데, 프론트엔드기술스택 문서 7절이 두 토큰 모두 httpOnly 쿠키로 관리하기로 결론을 내렸다. 두 문서가 어긋난 상태로 구현에 들어가면 프론트엔드가 존재하지 않는 응답 필드를 읽게 되므로, 이 문서를 쿠키 발급 방식으로 맞추고 그에 따라 새로 필요해진 요청 위조 방지 규칙을 2.8절에 추가했다.

## 2. 공통 설계 규칙

### 2.1 기본 URL과 버전 관리

Base URL은 `https://api.j-bank.internal/api/v1` 이다. 버전은 URI 경로에 명시하는 방식을 택했다. 헤더 기반 버전 관리보다 캐시나 로그에서 버전을 구분하기 쉽고, API 게이트웨이 라우팅 규칙을 단순하게 유지할 수 있기 때문이다.

### 2.2 인증

인증은 쿠키 기반이다. 고객용 엔드포인트는 API-011 로그인 시점에 서버가 발급한 쿠키를 브라우저가 자동으로 실어 보내는 것으로 인증을 통과한다. 클라이언트가 `Authorization` 헤더를 직접 구성하지 않는다.

발급되는 쿠키는 세 종류다.

| 쿠키 | 수명 | 속성 | 용도 |
|---|---|---|---|
| `access_token` | 15분 | HttpOnly, Secure, SameSite=Lax, Path=/ | 요청 인증 |
| `refresh_token` | 14일 | HttpOnly, Secure, SameSite=Lax, Path=/ | 만료된 인증 쿠키 재발급 |
| `XSRF-TOKEN` | 14일 | Secure, SameSite=Lax, Path=/ | 상태 변경 요청 위조 방지, 2.8절 |

인증 토큰과 갱신 토큰에는 종류 표시(`token_type`: `ACCESS`, `REFRESH`)가 들어 있고, 서버는 쿠키마다 맞는 종류만 받는다. 갱신 토큰을 `access_token`에 넣으면 401 `COMMON_002_UNAUTHORIZED`, 인증 토큰으로 재발급을 부르면 401 `AUTH_003_REFRESH_TOKEN_INVALID`다. 표시가 생기기 전에 발급된 토큰의 처리는 ADR 0017에 있다.

앞의 두 개는 HttpOnly이므로 자바스크립트가 값을 읽을 수 없다. 세 번째는 클라이언트가 읽어 요청 헤더에 복사해야 하므로 의도적으로 HttpOnly를 붙이지 않는다.

토큰 자체를 클라이언트에 노출하지 않는 방식을 택한 이유는 두 가지다. 첫째, 스크립트 주입 공격이 성공했을 때 메모리나 로컬 저장소에 있는 값은 그대로 읽히지만 HttpOnly 쿠키는 브라우저가 접근 자체를 차단한다. 둘째, 인증 쿠키가 브라우저에 있으면 프론트엔드의 서버 사이드 렌더링과 미들웨어가 요청 단계에서 인증 상태를 직접 확인할 수 있다. 값을 클라이언트 메모리에만 두면 새로고침 시점에 서버가 그 값에 접근할 방법이 없다.

세 쿠키 모두 `Path=/`로 발급한다. 갱신 쿠키의 경로를 인증 엔드포인트로 좁히는 것이 더 안전하지만, 배포 구조상 브라우저가 실제로 호출하는 경로는 프론트엔드 도메인의 프록시 경로이고 백엔드의 엔드포인트 경로와 일치하지 않는다. 경로를 좁히면 프록시가 그 값을 매번 재작성해야 하고, 재작성 규칙이 어긋나면 갱신이 조용히 실패한다. 경로 제한을 포기하는 대신 갱신 쿠키에 로테이션과 재사용 탐지를 적용해 위험을 낮춘다.

프론트엔드 프록시는 백엔드가 내려준 `Set-Cookie` 헤더를 브라우저로 중계할 때 `Domain` 속성을 제거하고 `Path`를 `/`로 정규화한다. 백엔드 도메인이 그대로 남으면 브라우저가 다른 사이트의 쿠키로 판단해 저장하지 않는다.

운영자용 엔드포인트(`/api/v1/admin/**`와 `PATCH /accounts/{accountId}/status`)는 고객과 다른 운영자 계정으로만 호출할 수 있다(ADR 0016). 전용 필터체인이 인증(401 COMMON_002) → 비밀번호 변경 필요(403 AUTH_007) → 역할(403 COMMON_003) → 위조 방지 토큰(403 COMMON_007) 순으로 판정한다. 역할은 토큰에 넣지 않고 요청마다 DB에서 읽어, 역할 변경과 사용 중지가 다음 요청부터 적용된다(ADR 0019). 고객 쿠키와 운영자 쿠키가 함께 있으면 경로에 맞는 쪽을 쓴다.

| 쿠키 | 수명 | 속성 | 용도 |
|---|---|---|---|
| `operator_token` | 30분 | HttpOnly, Secure, SameSite=Lax, Path=/ | 운영자 인증. 갱신 토큰은 없고 만료되면 다시 로그인한다 |
| `OPERATOR-XSRF-TOKEN` | 30분 | Secure, SameSite=Lax, Path=/ | 운영자의 상태 변경 요청 위조 방지. 값은 `X-CSRF-TOKEN` 헤더로 보낸다 |

### 2.3 Idempotency-Key

금전 이동을 유발하는 API, 즉 입금, 출금, 이체와 예약이체 등록은 `Idempotency-Key` 헤더를 필수로 요구한다. 클라이언트가 생성한 UUID를 헤더에 담아 전달하면, 서버는 동일 키로 재요청이 들어왔을 때 원래 처리 결과를 그대로 반환하고 중복 처리를 하지 않는다. 키에는 유효기간이 없다. 유니크 제약으로 지키므로 언제 다시 보내도 처음 거래의 현재 상태를 돌려준다. 그사이 취소됐다면 `CANCELLED`가 온다.

값은 `8-4-4-4-12` 16진수 UUID만 받는다(대소문자 모두). 다른 형식은 400(COMMON_001)이다. 서버가 만드는 거래는 `SUBSCRIBE-{계약번호}` 같은 키를 쓰는데, 형식을 제한하지 않았을 때는 고객이 그 키로 1원을 먼저 출금해 두고 돈이 빠지지 않는 상품 가입을 만들 수 있었다. 가입 출금 키의 거래가 이미 있으면 서버도 성공으로 보지 않고 409(COMMON_005)로 가입 전체를 되돌린다.

키는 화면 진입 시점이 아니라 제출 버튼을 누르는 시점에 생성한다. 미리 만들어두면 사용자가 금액을 고쳐 입력한 뒤 제출해도 같은 키가 재사용되어 최초 입력값 기준으로 멱등 처리가 꼬인다. 반대로 응답이 끊겨 같은 내용을 다시 보낼 때는 같은 키를 써야 두 번 처리되지 않는다. 화면은 고객에게 결과를 보여줄 때까지 내용별로 키를 기억해, 화면을 나갔다 와도 같은 내용이면 같은 키를 쓴다. 결과를 보여줬거나 내용(메모 포함)이 바뀌면 새 키를 만든다. 500 응답은 커밋됐을 수 있어 거절로 보지 않는다. 계좌번호가 들어 있어 브라우저 저장소에는 두지 않으므로 새로고침하면 잊는다.

### 2.4 공통 응답 포맷

성공 응답과 실패 응답 모두 동일한 봉투 구조를 사용한다.

성공 시:
```json
{
  "success": true,
  "data": { },
  "error": null
}
```

실패 시:
```json
{
  "success": false,
  "data": null,
  "error": {
    "code": "TXN_001_INSUFFICIENT_BALANCE",
    "message": "출금 가능 금액을 초과했습니다."
  }
}
```

`data` 필드의 JSON 키는 카멜케이스를 사용한다. 데이터베이스 컬럼은 ERD 문서에 정의된 스네이크케이스를 그대로 쓰지만, JPA/Jackson 계층에서 API 응답 시점에 카멜케이스로 자동 변환되는 것을 전제로 한다.

### 2.5 페이지네이션

목록 조회 API는 `page`(0부터 시작), `size`(기본값 20, 최대 100), `sort` 쿼리 파라미터를 공통으로 받는다. 응답은 다음 구조로 감싼다.

```json
{
  "success": true,
  "data": {
    "content": [ ],
    "page": 0,
    "size": 20,
    "totalElements": 137,
    "totalPages": 7
  },
  "error": null
}
```

고객별 계좌(API-017), 상품, 계약 목록은 순서를 고유 키로 고정한다. `sort`를 생략하면 계좌는 `accountId`, 상품은 `productCode`, 계약은 `contractId` 오름차순이다. `sort`를 주면 그 정렬을 따르되 값이 같은 행끼리는 고유 키 오름차순으로 정한다. ORDER BY가 없으면 PostgreSQL은 행이 갱신될 때 순서를 바꿔 돌려줄 수 있어, 첫 원소의 의미가 달라지고 페이지 사이에 중복·누락이 생기기 때문이다. 거래내역은 거래 ID 내림차순(최신순)이 기본이고, 다른 정렬을 요청해도 거래 ID 내림차순을 마지막 기준으로 붙인다. 
운영자 목록(감사로그, 이상거래, 고객, 계좌 거래내역, 해제 요청)은 쪽 번호 대신 커서를 쓴다. 응답은 `content`와 `nextCursor`이고, `nextCursor`를 `cursor`로 그대로 돌려보내면 이어지는 행을 받는다. 마지막이면 `null`이다. 항상 최신순이며 `size`는 최대 100이다. 계속 쌓이는 기록을 쪽 번호로 읽으면 그사이 새 행이 들어와 같은 행이 두 번 나오고, 전체 건수를 세느라 표를 모두 읽게 되기 때문이다. 잘못된 커서는 400이다.

### 2.6 날짜와 금액 표현

날짜와 시간은 ISO 8601(`2026-07-21T09:30:00+09:00`)로 표현한다. 금액은 JSON에서 부동소수점 오차를 피하기 위해 문자열로 표현하며, 서버 내부에서는 `NUMERIC(19,2)`로 정확히 계산한 값을 문자열로 직렬화한다.

### 2.7 공통 에러코드

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 요청 필드 형식 또는 필수값 검증 실패 |
| COMMON_002_UNAUTHORIZED | 401 | 인증 쿠키 누락 또는 만료 |
| COMMON_003_FORBIDDEN | 403 | 인증은 되었으나 해당 자원에 대한 권한 없음 |
| COMMON_004_NOT_FOUND | 404 | 요청한 자원이 존재하지 않음 |
| COMMON_005_CONFLICT | 409 | 상태 충돌(중복 요청, 동시성 충돌 등) |
| COMMON_006_INTERNAL_ERROR | 500 | 서버 내부 오류 |
| COMMON_007_CSRF_TOKEN_INVALID | 403 | 위조 방지 토큰 누락 또는 쿠키 값과 헤더 값 불일치 |
| COMMON_008_METHOD_NOT_ALLOWED | 405 | 지원하지 않는 HTTP 메서드(`Allow` 헤더 참고) |
| COMMON_009_UNSUPPORTED_MEDIA_TYPE | 415 | 지원하지 않는 Content-Type. 요청 본문은 `application/json`만 받는다 |
| COMMON_010_TOO_MANY_REQUESTS | 429 | 인증번호 발급, 예금주 조회, 체험 로그인·조회의 횟수 제한 초과, 서버 로그 검색의 동시 실행 한도 초과 |
| COMMON_011_SERVICE_UNAVAILABLE | 503 | Redis 장애로 인증이나 횟수 제한을 확인할 수 없음. 확인 없이 통과시키지 않는다. 로그 저장소가 응답하지 않아 서버 로그를 찾을 수 없음 |

해석할 수 없는 본문이나 경로 값(없는 날짜, 모르는 enum 값, 숫자가 아닌 번호)은 500이 아니라 400(COMMON_001)이다.

도메인별 에러코드는 각 절에서 개별적으로 정의한다.

### 2.8 상태 변경 요청의 위조 방지

쿠키 기반 인증으로 전환하면서 새로 관리해야 하는 위험이 요청 위조다. 브라우저는 쿠키를 요청마다 자동으로 실어 보내므로, 다른 사이트가 사용자 브라우저를 통해 이체 요청을 몰래 발생시킬 수 있다. 토큰을 헤더로 직접 실어 보내던 v1.0 설계에는 없던 문제다.

방어는 두 겹이다.

첫째는 `SameSite=Lax`다. 이 속성이 붙은 쿠키는 다른 사이트에서 시작된 POST 요청에 실리지 않는다. 상태를 바꾸는 모든 엔드포인트가 POST, PATCH, DELETE이므로 이 설정만으로도 대부분의 교차 사이트 요청이 차단된다.

둘째는 쿠키와 헤더를 동시에 제출하는 방식이다. 로그인 시 서버가 무작위 값을 생성해 `XSRF-TOKEN` 쿠키로 내려주고, 클라이언트는 그 값을 읽어 `X-CSRF-TOKEN` 헤더에 담아 보낸다. 서버는 두 값의 일치를 검증한다.

이 방식이 유효한 이유는 공격자가 쿠키를 요청에 실리게 만들 수는 있어도 그 값을 읽을 수는 없다는 점에 있다. 다른 사이트의 스크립트는 브라우저의 출처 정책 때문에 우리 도메인의 쿠키를 읽지 못하므로, 헤더에 올바른 값을 채워 넣을 수 없다. 서버가 세션별 토큰을 따로 저장하지 않아도 되는 것이 이 방식의 실무적 이점이다.

적용 대상은 다음과 같다.

| 구분 | 대상 | 검증 |
|---|---|---|
| 검증 생략 | GET 요청 전체 | 상태를 바꾸지 않음 |
| 검증 생략 | API-011 로그인, API-001 가입, API-025·026 가입 휴대폰 인증 | 로그인 전이라 아직 토큰이 없음 |
| 검증 수행 | 그 외 POST, PATCH, DELETE 전체 | 쿠키와 헤더 값 일치 |

갱신 요청(API-014)도 검증 대상에 포함한다. 공격자가 갱신을 강제로 유발해서 얻을 정보는 없지만, 갱신마다 토큰이 교체되므로 반복 유발로 사용자를 로그아웃시킬 수 있다. `XSRF-TOKEN`의 수명을 갱신 쿠키와 같게 두어 인증 쿠키가 만료된 상태에서도 검증이 성립하게 한다.

검증에 실패하면 `COMMON_007_CSRF_TOKEN_INVALID`를 403으로 반환한다. 이 검증은 전역 필터에서 처리하므로 개별 엔드포인트 명세에는 반복해서 표기하지 않는다.

## 3. API 목록 요약표

| API ID | Method | Endpoint | 설명 | 관련 FR | 인증 |
|---|---|---|---|---|---|
| API-001 | POST | /customers | 고객 등록 및 CDD | FR-ACC-001 | 불필요 |
| API-002 | POST | /accounts | 계좌 개설 | FR-ACC-002 | 필요 |
| API-003 | GET | /accounts/{accountId} | 계좌 상세 조회 | FR-ACC-005 | 필요 |
| API-004 | PATCH | /accounts/{accountId}/status | 계좌 정지·휴면 전환 | FR-ACC-003 | 필요, 처리·관리자 |
| API-005 | DELETE | /accounts/{accountId} | 계좌 해지 | FR-ACC-004 | 필요 |
| API-006 | POST | /accounts/{accountId}/deposit | 입금 처리 | FR-TXN-001 | 필요 |
| API-007 | POST | /accounts/{accountId}/withdraw | 출금 처리 | FR-TXN-002 | 필요 |
| API-008 | POST | /transfers | 계좌이체 | FR-TXN-003 | 필요 |
| API-009 | GET | /accounts/{accountId}/balance | 잔액 조회 | FR-TXN-004 | 필요 |
| API-010 | GET | /accounts/{accountId}/transactions | 거래내역 조회 | FR-TXN-005 | 필요 |
| API-011 | POST | /auth/login | 로그인 | FR-AUTH-001 | 불필요 |
| API-012 | POST | /products/{productCode}/subscriptions | 상품 가입 | FR-PRD-001 | 필요 |
| API-013 | POST | /customers/{customerId}/edd | 강화된 고객확인 등록 | FR-ACC-006 | 필요, 본인 |
| API-014 | POST | /auth/refresh | 토큰 재발급 | FR-AUTH-001 | 갱신 쿠키 |
| API-015 | POST | /auth/logout | 로그아웃 | FR-AUTH-001 | 필요 |
| API-016 | POST | /transfers/{transactionId}/otp-verifications | 고액이체 2차 인증 검증 | FR-AUTH-003 | 필요 |
| API-017 | GET | /customers/{customerId}/accounts | 고객별 계좌 목록 조회 | FR-ACC-005 | 필요 |
| API-018 | GET | /products | 상품 목록 조회 | FR-PRD-001 | 불필요 |
| API-019 | GET | /customers/{customerId}/contracts | 고객별 가입 계약 조회 | FR-PRD-001 | 필요 |
| API-020 | GET | /admin/audit-logs | 감사 로그 조회 | FR-SUP-001 | 필요, 운영자 |
| API-021 | GET | /admin/ctr-reports | 고액현금거래 보고대상 조회 | FR-SUP-004 | 필요, 운영자 |
| API-022 | GET | /admin/suspicious-transactions | 이상거래 탐지 결과 조회 | FR-SUP-003 | 필요, 운영자 |
| API-023 | POST | /admin/auth/login | 운영자 로그인 | FR-ACC-003 | 불필요 |
| API-024 | POST | /admin/auth/logout | 운영자 로그아웃 | FR-ACC-003 | 필요, 운영자 |
| API-025 | POST | /customers/phone-verifications | 가입 휴대폰 인증번호 발급 | FR-AUTH-004 | 불필요 |
| API-026 | POST | /customers/phone-verifications/{verificationId}/confirm | 가입 휴대폰 인증번호 확인 | FR-AUTH-004 | 불필요 |
| API-027 | POST | /transfers/recipient-lookups | 예금주 조회 | FR-TXN-007 | 필요 |
| API-028 | GET | /transfers/recent-recipients | 최근 받는 계좌 | FR-TXN-007 | 필요 |
| API-029 | POST | /scheduled-transfers | 예약·자동이체 등록 | FR-TXN-008 | 필요 |
| API-030 | POST | /scheduled-transfers/{scheduledTransferId}/otp-verifications | 고액 예약 인증 확인 | FR-TXN-008 | 필요, 본인 |
| API-031 | GET | /scheduled-transfers, /{scheduledTransferId}, /{scheduledTransferId}/runs | 예약 목록·상세·회차 결과 | FR-TXN-008 | 필요, 본인 |
| API-032 | POST | /scheduled-transfers/{scheduledTransferId}/cancel | 예약·자동이체 취소 | FR-TXN-008 | 필요, 본인 |
| API-033 | POST | /admin/auth/demo-login | 체험 로그인 | FR-SUP-005 | 불필요 |
| API-034 | GET, POST | /admin/me, /admin/me/password | 내 정보, 비밀번호 변경 | FR-SUP-005 | 필요, 운영자 |
| API-035 | GET, POST, PATCH | /admin/operators 아래 | 운영자 관리 | FR-SUP-005 | 필요, 관리자 |
| API-036 | GET | /admin/summary | 처리할 일의 건수 | FR-SUP-005 | 필요, 운영자 |
| API-037 | POST | /admin/customers/search | 고객 검색 | FR-SUP-005 | 필요, 운영자 |
| API-038 | GET | /admin/customers/{customerId} | 고객 상세 | FR-SUP-005 | 필요, 운영자 |
| API-039 | GET | /admin/accounts/{accountId}, /transactions | 계좌 상세와 거래내역 | FR-SUP-005 | 필요, 운영자 |
| API-040 | GET, POST | /admin/accounts/{accountId}/release-requests, /admin/release-requests 아래 | 해제 요청·승인·반려·취소 | FR-ACC-003 | 조회는 운영자, 처리는 처리·관리자 |
| API-041 | POST | /admin/suspicious-transactions/{id}/assign, /conclude | 이상거래 맡기, 결론 | FR-SUP-003 | 필요, 처리·관리자 |
| API-042 | GET | /admin/batch/jobs, /admin/batch/executions | 배치 잡 현황과 실행 이력 | FR-SUP-005 | 필요, 운영자 |
| API-043 | GET | /admin/reconciliations, /{reconciliationId} | 원장 대사 결과와 어긋난 계좌 | FR-SUP-005 | 필요, 운영자 |
| API-045 | GET | /admin/daily-closings, /{closingId}, /{closingId}/accounts/{account}/entries | 일마감, 일계표, 계정 내역 | FR-SUP-006 | 필요, 운영자 |
| API-044 | POST | /admin/server-logs/search | 서버 로그 검색 | FR-SUP-005 | 필요, 조회·처리·관리자(체험 불가) |
| API-046 | GET | /contracts/{contractNumber}/termination | 중도해지 예상 조회 | FR-PRD-004 | 필요, 본인 |
| API-047 | POST | /contracts/{contractNumber}/termination | 중도해지 | FR-PRD-004 | 필요, 본인 |
| API-048 | POST | /contracts/{contractNumber}/unpaid-payout | 받지 못한 돈 받기 | FR-PRD-005 | 필요, 본인 |
| API-049 | GET | /customers/{customerId}/contracts/unpaid | 받지 못한 돈이 있는 계약 | FR-PRD-005 | 필요, 본인 |

이하 상세 명세에서 Endpoint는 `/api/v1` 접두어를 생략하고 표기한다.

## 4. 인증 API

### API-011 POST /auth/login

**설명**: 로그인ID와 비밀번호로 인증하고 인증 쿠키를 발급한다.

요청:
```json
{
  "loginId": "jungminsung01",
  "password": "plaintext-password"
}
```

응답(200) 헤더:
```
Set-Cookie: access_token=eyJhbGciOi...; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=900
Set-Cookie: refresh_token=eyJhbGciOi...; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=1209600
Set-Cookie: XSRF-TOKEN=8f2c4a91...; Secure; SameSite=Lax; Path=/; Max-Age=1209600
```

응답(200) 본문:
```json
{
  "success": true,
  "data": {
    "customerId": "CUST-000123",
    "name": "정민성",
    "accessTokenExpiresAt": "2026-07-21T09:45:00+09:00",
    "csrfToken": "8f2c4a91..."
  },
  "error": null
}
```

본문에는 토큰 값을 담지 않는다. 클라이언트가 필요한 것은 화면에 표시할 사용자 정보와, 인증이 언제 만료되는지 미리 알기 위한 만료 시각뿐이다. `csrfToken`은 쿠키를 읽을 수 없는 서버 사이드 렌더링 경로에서 첫 요청을 구성할 때 쓰라고 함께 내려주는 값이며, 쿠키에 실린 값과 동일하다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| AUTH_001_INVALID_CREDENTIALS | 401 | 로그인ID 또는 비밀번호 불일치 |
| AUTH_002_ACCOUNT_LOCKED | 423 | 비밀번호 5회 연속 실패로 잠긴 계정 |

비밀번호는 bcrypt로 해시 검증하며, 연속 실패 횟수는 Redis에 키 단위로 카운트하고 일정 시간 후 자동 만료시킨다.

### API-014 POST /auth/refresh

**설명**: 만료된 인증 쿠키를 갱신 쿠키로 재발급한다.

요청 본문은 없다. 갱신 쿠키가 요청에 자동으로 실리므로 클라이언트가 토큰 값을 다룰 필요가 없다. 요청 헤더에 `X-CSRF-TOKEN`은 필요하다(2.8절).

응답(200)은 API-011과 동일하게 세 쿠키를 모두 새 값으로 교체하고, 본문에는 갱신된 만료 시각과 새 위조 방지 토큰을 담는다.

```json
{
  "success": true,
  "data": {
    "accessTokenExpiresAt": "2026-07-21T10:00:00+09:00",
    "csrfToken": "b71d05e3..."
  },
  "error": null
}
```

갱신 쿠키는 재발급 시마다 새 값으로 교체하는 로테이션 방식을 적용한다. 발급된 토큰의 식별자는 Redis에 화이트리스트로 관리하고, 이미 사용된 토큰이 다시 들어오면 탈취를 의심할 근거로 보아 해당 사용자의 토큰 계열 전체를 폐기하고 재로그인을 요구한다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| AUTH_003_REFRESH_TOKEN_INVALID | 401 | 갱신 쿠키 만료, 위조, 이미 사용되어 폐기된 토큰 또는 갱신 토큰이 아닌 토큰(이 경우 기존 세션은 유지) |

### API-015 POST /auth/logout

**설명**: 현재 세션의 갱신 토큰을 서버 측 화이트리스트에서 제거하고, 세 쿠키를 모두 만료시킨다.

응답(204) 헤더:
```
Set-Cookie: access_token=; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=0
Set-Cookie: refresh_token=; HttpOnly; Secure; SameSite=Lax; Path=/; Max-Age=0
Set-Cookie: XSRF-TOKEN=; Secure; SameSite=Lax; Path=/; Max-Age=0
```

본문은 없다. 인증 쿠키는 자체 만료 시간이 남아 있어도 화이트리스트에서 제거된 계열이므로 갱신이 불가능하고, 남은 15분이 지나면 완전히 무효가 된다.

### API-016 POST /transfers/{transactionId}/otp-verifications

**설명**: FR-AUTH-003. 임계금액을 초과하는 이체 요청 시 API-008이 즉시 완료되지 않고 `PENDING_OTP` 상태로 대기하는데, 이 엔드포인트로 OTP를 검증해야 이체가 최종 실행된다.

요청:
```json
{
  "otpCode": "482910"
}
```

응답(200):
```json
{
  "success": true,
  "data": {
    "transactionId": "TXN-2026-0009983",
    "status": "COMPLETED",
    "processedAt": "2026-07-21T09:31:20+09:00"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| AUTH_004_OTP_MISMATCH | 400 | 입력한 OTP가 발급된 값과 다름 |
| AUTH_005_OTP_EXPIRED | 410 | OTP 유효시간(3분) 경과 |
| TXN_005_TRANSACTION_NOT_PENDING | 409 | 이미 완료되었거나 만료되어 취소된 거래, 또는 맞는 번호를 이미 받아 처리 중인 거래 |
| ACC_009_ACCOUNT_STATUS_INVALID | 409 | 번호는 맞지만 보내는 계좌가 그사이 정지·휴면됨. 이체를 취소하고 지급정지를 푼다 |
| TXN_004_COUNTERPARTY_ACCOUNT_INVALID | 409 | 번호는 맞지만 받는 계좌가 그사이 정지·휴면됨. 이체를 취소하고 지급정지를 푼다 |

검증에 성공하면 대기 중이던 지급정지 금액이 실제 출금으로 확정된다. 실패 횟수가 한도를 넘거나 유효시간이 지나면 거래가 취소되고 지급정지가 해제된다. 지급정지 금액의 정의는 ERD 문서 2.2절에 있다.

### API-025 POST /customers/phone-verifications

**설명**: FR-AUTH-004. 가입할 휴대폰번호로 6자리 인증번호를 발급한다. 요청은 `phone` 하나다. 숫자만 남겨 `01`로 시작하는 10~11자리인지 확인하고, 횟수 제한과 비교에도 이 값을 쓴다. 하이픈이나 공백을 바꿔도 같은 번호다.

응답(201):
```json
{
  "success": true,
  "data": {
    "verificationId": "5f0c0c1e-1f0b-4c36-9b0a-0d5b8f1f2a11",
    "expiresAt": "2026-12-24T10:03:00+09:00",
    "demoOtpCode": "482910"
  },
  "error": null
}
```

`demoOtpCode`는 `jbank.signup.phone-verification.demo-expose`를 켠 환경에만 있다(기본 꺼짐). 이미 가입한 번호여도 같은 응답을 준다. 가입 여부를 알려주면 번호로 고객인지 확인할 수 있기 때문이다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 휴대폰번호 형식 오류 |
| COMMON_010_TOO_MANY_REQUESTS | 429 | 30초 안의 재요청 또는 같은 번호의 1시간 6번째 요청 |
| COMMON_011_SERVICE_UNAVAILABLE | 503 | Redis 장애 |

### API-026 POST /customers/phone-verifications/{verificationId}/confirm

요청은 `otpCode`다. 맞으면 200이고, 그때부터 10분 동안 API-001에 한 번 쓸 수 있다. 비교와 실패 횟수 증가를 Redis 스크립트 하나로 처리해 동시에 여러 번 보내도 5회를 넘겨 시도할 수 없다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| AUTH_004_OTP_MISMATCH | 400 | 번호가 다름(4번째까지). 다시 입력할 수 있다 |
| AUTH_006_PHONE_VERIFICATION_REQUIRED | 400 | 5번째 오입력, 만료, 없는 ID. 새 번호를 받아야 한다 |
| COMMON_011_SERVICE_UNAVAILABLE | 503 | Redis 장애 |

## 5. 고객/계좌 API

### API-001 POST /customers

**설명**: FR-ACC-001. 신규 고객을 등록하고 CDD를 수행한다. API-026으로 확인을 마친 `phoneVerificationId`가 필수이고, 인증한 번호와 `phone`이 같아야 한다. 인증은 가입 전에 원자적으로 선점하므로 같은 ID로 동시에 가입해도 한 명만 생긴다. 중복 실명번호처럼 DB가 되돌려진 것이 확실하면 남은 시간 동안 다시 쓸 수 있다.

요청:
```json
{
  "name": "정민성",
  "residentRegNo": "900101-1******",
  "birthDate": "1990-01-01",
  "phone": "010-1234-5678",
  "phoneVerificationId": "5f0c0c1e-1f0b-4c36-9b0a-0d5b8f1f2a11",
  "address": "서울특별시 강남구 ...",
  "occupation": "회사원",
  "identityVerificationMethod": "NON_FACE_TO_FACE",
  "transactionPurpose": "생활자금 관리",
  "fundSource": "근로소득"
}
```

응답(201):
```json
{
  "success": true,
  "data": {
    "customerId": "CUST-000123",
    "kycGrade": "GENERAL",
    "amlRiskLevel": "LOW",
    "status": "ACTIVE"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_001_DUPLICATE_RESIDENT_REG_NO | 409 | 이미 등록된 실명번호로 재등록 시도(기존 CIF로 안내) |
| ACC_002_IDENTITY_VERIFICATION_FAILED | 422 | 실명확인 대조 실패 |
| ACC_011_DUPLICATE_LOGIN_ID | 409 | 이미 쓰는 로그인ID. 화면은 휴대폰번호를 로그인ID로 쓴다 |
| AUTH_006_PHONE_VERIFICATION_REQUIRED | 400 | 인증이 없거나, 끝나지 않았거나, 10분이 지났거나, 번호가 다르거나, 이미 쓴 인증 |
| COMMON_001_VALIDATION_FAILED | 400 | 필수 필드 누락 또는 실명번호 형식 오류 |

`amlRiskLevel`이 `HIGH`로 산정되면 `data.eddRequired`가 `true`로 함께 반환되며, 클라이언트는 API-013으로 EDD 절차를 이어가야 한다.

### API-013 POST /customers/{customerId}/edd

**설명**: FR-ACC-006. 고위험 고객의 거래목적과 자금원천을 추가로 확인한다. 고객 본인만 등록할 수 있고, 다른 고객ID면 존재 여부와 상관없이 403(COMMON_003)이다. 이력의 `assessedBy`는 `CUSTOMER`로 남는다.

요청:
```json
{
  "transactionPurpose": "해외거주 가족 생활비 송금",
  "fundSource": "부동산 임대소득",
  "supportingDocumentRef": "DOC-2026-004521"
}
```

응답(200):
```json
{
  "success": true,
  "data": {
    "customerId": "CUST-000123",
    "amlRiskLevel": "MEDIUM",
    "eddCompletedAt": "2026-07-21T10:00:00+09:00"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_003_EDD_EVIDENCE_INSUFFICIENT | 422 | 소명 자료 불충분으로 위험도 재평가 불가 |
| ACC_004_CUSTOMER_NOT_HIGH_RISK | 409 | 고위험으로 분류되지 않은 고객에 대한 EDD 요청 |

처리 결과는 CustomerRiskAssessmentHistory 테이블에 이력으로 적재되며, 이 API는 판정 이력을 갱신할 뿐 이전 이력을 덮어쓰지 않는다.

### API-002 POST /accounts

**설명**: FR-ACC-002. CDD를 완료한 고객이 신규 계좌를 개설한다.

요청:
```json
{
  "customerId": "CUST-000123",
  "productType": "DEMAND_DEPOSIT",
  "initialDeposit": "50000.00"
}
```

응답(201):
```json
{
  "success": true,
  "data": {
    "accountId": "ACCT-2026-000045",
    "accountNumber": "110-123-456789",
    "status": "ACTIVE",
    "openedAt": "2026-07-21T09:00:00+09:00"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_005_CDD_NOT_COMPLETED | 403 | CDD 미완료 고객의 계좌 개설 시도 |
| ACC_006_CUSTOMER_STATUS_INVALID | 409 | 정지 또는 해지 상태 고객 |

### API-003 GET /accounts/{accountId}

응답(200):
```json
{
  "success": true,
  "data": {
    "accountId": "ACCT-2026-000045",
    "accountNumber": "110-123-456789",
    "customerId": "CUST-000123",
    "productType": "DEMAND_DEPOSIT",
    "status": "ACTIVE",
    "openedAt": "2026-07-21T09:00:00+09:00",
    "closedAt": null
  },
  "error": null
}
```

요청자가 계좌 소유주 본인이 아니면 `COMMON_003_FORBIDDEN`을 반환한다. 이 검증은 FR-AUTH-002에서 공통으로 정의한 권한 검증 로직을 재사용한다.

### API-017 GET /customers/{customerId}/accounts

목록 조회 공통 규칙(2.5절)을 따르며, `status` 쿼리 파라미터로 상태를 필터링할 수 있다. 여러 상태는 `status=ACTIVE,SUSPENDED`처럼 쉼표로 잇거나 파라미터를 반복하며, 그중 하나에 해당하는 계좌를 반환한다. 생략하거나 비우면 전체를 반환한다. 화면은 첫 페이지만 쓰므로 받은 뒤에 거르지 않고 이 필터를 쓴다. 해지 계좌가 한 페이지를 채우면 정상 계좌를 놓치기 때문이다. 응답의 `content` 배열 원소는 API-003 응답과 동일한 형태이되 잔액 관련 필드를 함께 포함한다. 필드 구성은 API-009와 같다.

### API-004 PATCH /accounts/{accountId}/status

**설명**: FR-ACC-003. 처리·관리자가 계좌를 정지하거나 휴면으로 바꾼다. `reason`은 1~200자 필수이고 감사로그에 남는다. 정상으로 되돌리는 것은 API-040으로만 한다. 해제만 막으면 휴면을 거쳐 우회할 수 있어 휴면의 해제도 승인을 받는다.

요청:
```json
{
  "targetStatus": "SUSPENDED",
  "reason": "이상거래 의심으로 임시 정지"
}
```

응답(200):
```json
{
  "success": true,
  "data": {
    "accountId": "ACCT-2026-000045",
    "previousStatus": "ACTIVE",
    "status": "SUSPENDED"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_007_INVALID_STATUS_TRANSITION | 409 | 상태 머신 규칙상 허용되지 않는 전이(예: 해지 계좌를 다시 활성화) |
| ACC_015_RELEASE_APPROVAL_REQUIRED | 409 | `targetStatus`가 `ACTIVE`. 해제는 승인을 받아야 한다 |

변경 전후 상태, 사유, 행위자(`OPERATOR`와 운영자 번호)가 같은 트랜잭션에서 AuditLog에 남는다. 기록하지 못하면 상태도 바뀌지 않는다. 대기 중인 해제 요청이 있으면 함께 닫는다. 고객이 직접 해지하면 `CUSTOMER`와 고객 번호로 남는다.

### API-005 DELETE /accounts/{accountId}

**설명**: FR-ACC-004. 잔액과 지급정지 금액이 0원이고, 가입 중인 상품과 이 계좌에서 나가는 진행 중인 예약이 없는 계좌만 해지할 수 있다.

응답(200):
```json
{
  "success": true,
  "data": {
    "accountId": "ACCT-2026-000045",
    "status": "CLOSED",
    "closedAt": "2026-07-21T11:00:00+09:00"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_008_BALANCE_NOT_ZERO | 409 | 잔액이 0원이 아닌 계좌의 해지 시도 |
| ACC_010_HOLD_AMOUNT_REMAINS | 409 | 인증 대기 중인 지급정지 금액이 남아 있는 계좌의 해지 시도 |
| ACC_012_PENDING_CREDIT_EXISTS | 409 | 반영을 기다리는 입금이나 이 계좌로 들어올 인증 대기 이체가 있는 계좌의 해지 시도 |
| ACC_013_ACTIVE_CONTRACT_EXISTS | 409 | 가입 중인 상품이 있는 계좌의 해지 시도. 만기에 원금과 이자를 받을 계좌라서 거부한다. 상품을 중도해지하거나 만기가 된 뒤 다시 시도한다. 지급을 보류한 계약이면 고객센터에 문의해야 한다 |
| ACC_014_SCHEDULED_TRANSFER_EXISTS | 409 | 이 계좌에서 나가는 예약·자동이체가 진행 중(만료되지 않은 인증 대기 포함). 먼저 취소해야 한다 |

잔액이 0원이어도 지급정지 금액이 남아 있으면 인증 대기 중인 거래가 존재한다는 뜻이므로 해지를 거부한다. 이체의 입금은 수신 계좌에 비동기로 반영되므로(ADR 0012), 보이는 잔액이 0원이어도 반영 대기 중이거나 이 계좌로 들어올 인증 대기 이체가 있으면 ACC_012로 거부한다. 반영 대기는 평소 1초 안에 끝나지만 과부하 때는 더 걸릴 수 있고, 인증 대기 이체는 인증 성공 또는 만료 처리(유효 3분 + 정리 주기 1분, 최대 약 4분)까지 남는다. 잠시 뒤 다시 시도하면 된다.

## 6. 거래 API

### API-006 POST /accounts/{accountId}/deposit

요청 헤더: `Idempotency-Key: {UUID}`, `X-CSRF-TOKEN: {token}`

요청:
```json
{
  "amount": "100000.00",
  "channel": "INTERNET_BANKING"
}
```

응답(201):
```json
{
  "success": true,
  "data": {
    "transactionId": "TXN-2026-0009981",
    "accountId": "ACCT-2026-000045",
    "type": "DEPOSIT",
    "amount": "100000.00",
    "balanceAfter": "150000.00",
    "processedAt": "2026-07-21T09:10:00+09:00"
  },
  "error": null
}
```

### API-007 POST /accounts/{accountId}/withdraw

요청 헤더: `Idempotency-Key: {UUID}`, `X-CSRF-TOKEN: {token}`

요청과 응답은 API-006과 동일한 구조이며 `type`이 `WITHDRAWAL`이다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| TXN_001_INSUFFICIENT_BALANCE | 409 | 출금 가능 금액 초과 |
| ACC_009_ACCOUNT_STATUS_INVALID | 409 | 정지 또는 해지 계좌에 대한 거래 시도 |

출금은 비관적 락(`SELECT ... FOR UPDATE`)으로 계좌 로우를 잠근 뒤 출금 가능 금액을 검증하고, 검증과 원장 기록을 하나의 DB 트랜잭션으로 묶어 커밋한다. 검증 기준은 잔액이 아니라 출금 가능 금액이다. 요구사항명세서 FR-TXN-002의 정의에 따라 잔액에서 지급정지 금액을 뺀 값이다.

### API-008 POST /transfers

요청 헤더: `Idempotency-Key: {UUID}` (필수), `X-CSRF-TOKEN: {token}` (필수)

요청:
```json
{
  "fromAccountNumber": "110-123-456789",
  "toAccountNumber": "110-987-654321",
  "amount": "3000000.00",
  "memo": "생활비"
}
```

응답(201), 임계금액 이하인 경우:
```json
{
  "success": true,
  "data": {
    "transactionId": "TXN-2026-0009982",
    "status": "COMPLETED",
    "fromAccountBalanceAfter": "1200000.00",
    "processedAt": "2026-07-21T09:15:00+09:00"
  },
  "error": null
}
```

응답(202), 임계금액을 초과해 2차 인증이 필요한 경우:
```json
{
  "success": true,
  "data": {
    "transactionId": "TXN-2026-0009983",
    "status": "PENDING_OTP",
    "fromAccountBalanceAfter": "15000000.00",
    "processedAt": null,
    "demoOtpCode": "482910"
  },
  "error": null
}
```

`demoOtpCode`는 서버 설정 `jbank.transfer.otp.demo-expose`를 켠 환경에서, 처음 인증 대기로 바뀐 이 응답에만 있다. 설정이 꺼져 있거나(기본값) 즉시 완료, 같은 `Idempotency-Key`의 재요청, API-016 응답이면 필드 자체가 없다. 인증번호는 로그에도 남지 않는다.

202 응답 시점에 이체 금액이 출금 계좌의 지급정지 금액으로 잡힌다. 같은 잔액으로 여러 건의 대기 거래를 만드는 것을 막기 위한 처리이며, 인증 실패나 만료 시 해제된다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| TXN_001_INSUFFICIENT_BALANCE | 409 | 출금계좌의 출금 가능 금액 부족 |
| TXN_002_SAME_ACCOUNT_TRANSFER | 400 | 출금계좌와 입금계좌가 동일 |
| TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND | 404 | 입금계좌 번호 불일치 |
| TXN_004_COUNTERPARTY_ACCOUNT_INVALID | 409 | 입금계좌가 정지 또는 해지 상태 |

이체는 두 계좌번호를 오름차순 정렬한 뒤 그 순서대로 락을 획득해 교착상태를 방지하고, 출금계좌 차변과 입금계좌 대변 원장 엔트리를 단일 트랜잭션으로 커밋한다.

### API-009 GET /accounts/{accountId}/balance

응답(200):
```json
{
  "success": true,
  "data": {
    "accountId": "ACCT-2026-000045",
    "balance": "1200000.00",
    "holdAmount": "0.00",
    "availableBalance": "1200000.00",
    "asOf": "2026-07-21T09:15:05+09:00"
  },
  "error": null
}
```

`balance`는 계좌의 잔액이고, `availableBalance`는 여기서 `holdAmount`를 뺀 출금 가능 금액이다. 출금과 이체의 검증 기준이 `availableBalance`이므로 화면에서도 이 값을 함께 보여줘야 사용자가 거절 사유를 이해할 수 있다.

잔액의 진실은 원장 엔트리 합산에 두고, 조회 응답은 계좌 테이블의 캐시 컬럼에서 읽는다. 두 값의 일치는 FR-TXN-006 정합성 검증 배치가 확인한다.

### API-010 GET /accounts/{accountId}/transactions

쿼리 파라미터: `page`, `size`, `type`(선택, DEPOSIT/WITHDRAWAL/TRANSFER_IN/TRANSFER_OUT), `from`, `to`(기간 필터)

목록 조회 공통 응답 포맷(2.5절)을 따르고 최신순이다. 각 원소에는 기존 필드에 더해 다음이 있다.

| 필드 | 설명 |
|---|---|
| `direction` | 이 계좌 기준 `IN` 또는 `OUT`. 내 계좌끼리의 이체도 보는 계좌에 따라 달라진다 |
| `counterpartyName`, `counterpartyAccountNumber` | 이체의 상대방. 입금·출금·이자·만기 원금이면 null |
| `balanceAfter` | 이 계좌의 거래 뒤 잔액. 원장이 없는 거래(인증 대기·취소)면 null |

받는 쪽에는 완료되어 반영된 이체만 준다. 인증 대기·취소된 이체는 보낸 계좌에서만 보인다. 받는 사람에게 오지 않은 돈과 보낸 사람의 이름·계좌번호를 알리지 않기 위해서다.

이체 입금은 비동기로 반영되지만(ADR 0012) 원래 거래 위치에 나온다. 그래서 위아래 줄의 `balanceAfter`가 이어지지 않을 수 있다. 상대방과 잔액은 한 페이지를 묶어서 조회하므로 SQL 수가 건수와 상관없이 같다.

### API-027 POST /transfers/recipient-lookups

**설명**: FR-TXN-007. 받는 계좌번호(`accountNumber`)로 예금주 이름(`recipientName`)을 준다. 조회지만 계좌번호가 URL과 접근 로그에 남지 않도록 POST를 쓴다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND | 404 | 없는 계좌 |
| TXN_004_COUNTERPARTY_ACCOUNT_INVALID | 409 | 정지 또는 해지된 계좌. 이름은 주지 않는다 |
| COMMON_010_TOO_MANY_REQUESTS | 429 | 고객당 10분에 30회 초과. 실패한 조회와 API-029 등록도 함께 센다 |
| COMMON_011_SERVICE_UNAVAILABLE | 503 | Redis 장애 |

### API-028 GET /transfers/recent-recipients

내가 완료한 이체의 받는 계좌를 최근 순으로 중복 없이 최대 5개 준다(`recipientName`, `accountNumber`). 내 계좌와 지금 거래할 수 없는 계좌는 뺀다. 화면은 여기서 고른 계좌도 API-027로 다시 확인한다.

### API-029 POST /scheduled-transfers

**설명**: FR-TXN-008. 근거는 ADR 0018에 있다.

요청 헤더: `Idempotency-Key: {UUID}`, `X-CSRF-TOKEN: {token}`

```json
{
  "fromAccountNumber": "110-000001-1",
  "toAccountNumber": "110-000002-3",
  "amount": "50000.00",
  "memo": "월세",
  "repeatType": "MONTHLY",
  "startDate": "2027-01-05",
  "dayOfMonth": 31,
  "endDate": "2027-12-31"
}
```

`repeatType`이 `ONCE`면 `startDate`에 한 번 보내고 `dayOfMonth`와 `endDate`는 보내지 않는다. `MONTHLY`면 `startDate` 당일 또는 그 뒤 첫 `dayOfMonth`에 처음 보낸다. 그 달에 없는 날이면 말일이다.

201이면 `status`가 `ACTIVE`다. 1천만 원을 넘으면 202와 `PENDING_OTP`이고, 인증을 마쳐야 시작된다. `demoOtpCode`는 API-008과 같은 설정을 따른다. 등록은 잔액을 묶지 않는다. 같은 `Idempotency-Key`로 다시 보내면 처음 결과를 준다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 내일~1년 밖의 시작일, 없는 날짜, 첫 실행일보다 빠른 종료일, 0 이하 금액 |
| TXN_002_SAME_ACCOUNT_TRANSFER | 400 | 두 계좌가 같음 |
| TXN_003, TXN_004 | 404, 409 | 받는 계좌가 없거나 거래할 수 없음 |
| SCH_001_LIMIT_EXCEEDED | 409 | 진행 중인 예약이 20건 |
| COMMON_010, COMMON_011 | 429, 503 | API-027과 같은 횟수 제한, Redis 장애 |

### API-030 POST /scheduled-transfers/{scheduledTransferId}/otp-verifications

요청은 API-016과 같다. 성공하면 `ACTIVE`가 된다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| AUTH_004_OTP_MISMATCH | 400 | 번호가 다름. 5번째도 같은 코드이지만 예약은 취소되고, 다음 요청부터 409다 |
| AUTH_005_OTP_EXPIRED | 410 | 3분이 지났고 아직 정리되기 전 |
| TXN_005_TRANSACTION_NOT_PENDING | 409 | 이미 시작됐거나 취소된 예약, 또는 맞는 번호를 이미 받아 처리 중인 예약 |

### API-031 예약 조회

- `GET /scheduled-transfers`: 내 예약의 페이지. 최신순이고, 인증하지 않은 채 만료되거나 취소된 예약은 빼고 준다. 각 원소에 다음 실행일(`nextDueDate`)과 마지막 회차 결과(`lastRun`)가 있다.
- `GET /scheduled-transfers/{scheduledTransferId}`: 한 건.
- `GET /scheduled-transfers/{scheduledTransferId}/runs`: 회차별 결과. 예정일(`dueDate`), 상태, 실제 시도 시각(`attemptedAt`), 실패 코드, 거래 ID가 있다.

남의 예약은 403이 아니라 404다. 번호를 차례로 넣어 예약이 있는지 알아낼 수 없게 한다.

### API-032 POST /scheduled-transfers/{scheduledTransferId}/cancel

진행 중(`ACTIVE`, `PENDING_OTP`)인 예약을 취소한다. 실행과 겹치면 먼저 잠근 쪽이 이긴다. 먼저 실행됐으면 그 회차는 완료로 남고 다음부터 멈추며, 먼저 취소됐으면 돈이 빠지지 않는다. 이미 취소한 예약이면 그대로 200이고, 모든 회차가 끝난 예약이면 409(TXN_005)다.

## 7. 상품 API

### API-018 GET /products

응답(200):
```json
{
  "success": true,
  "data": {
    "content": [
      {
        "productCode": "SAV-12M-001",
        "productName": "정기적금 12개월",
        "interestRate": "0.0320",
        "minSubscriptionAmount": "100000.00",
        "contractPeriodMonths": 12,
        "interestTaxRate": "0.154",
        "earlyTerminationRates": {
          "firstMonthRate": "0.001000",
          "tiers": [
            { "fromPercent": 0, "rate": "0.012800" },
            { "fromPercent": 50, "rate": "0.019200" },
            { "fromPercent": 75, "rate": "0.025600" }
          ]
        }
      }
    ],
    "page": 0,
    "size": 20,
    "totalElements": 4,
    "totalPages": 1
  },
  "error": null
}
```

금리는 비율이다(0.0320 = 3.2%). `earlyTerminationRates`는 지금 가입하면 적용되는 중도해지 금리표다. `firstMonthRate`는 가입하고 한 달이 되기 전, `tiers`는 그 뒤에 맡긴 날수가 계약 날수의 `fromPercent`% 이상일 때의 금리다.

### API-012 POST /products/{productCode}/subscriptions

계약 생성·초기 납입금 출금·원장 기록은 하나의 DB 트랜잭션에서 처리한다. 출금 시 계좌 소유권·활성 상태·지급정지를 제외한 출금 가능 금액을 검증하며, 어느 단계든 실패하면 계약과 금전 변경을 모두 롤백한다.

요청 헤더: `X-CSRF-TOKEN: {token}`, `Idempotency-Key: {UUID}`(필수)

요청:
```json
{
  "accountNumber": "110-123-456789",
  "subscriptionAmount": "500000.00"
}
```

응답(201):
```json
{
  "success": true,
  "data": {
    "contractNumber": "CTR-2026-000381",
    "productCode": "SAV-12M-001",
    "subscribedAt": "2026-07-21T09:20:00+09:00",
    "maturityAt": "2027-07-21T09:20:00+09:00"
  },
  "error": null
}
```

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | `Idempotency-Key`가 없거나 UUID가 아님 |
| PRD_001_MIN_AMOUNT_NOT_MET | 400 | 최소가입금액 미달 |
| PRD_002_PRODUCT_NOT_AVAILABLE | 409 | 판매 중지된 상품 |
| TXN_001_INSUFFICIENT_BALANCE | 409 | 지급정지 금액을 제외한 출금 가능 금액 부족 |
| COMMON_005_CONFLICT | 409 | 이 가입의 출금 키로 된 거래가 이미 있음. 가입 전체를 되돌린다 |

같은 고객이 같은 키와 같은 내용(상품·계좌·금액)으로 다시 보내면 처음 만든 계약을 준다. 그사이 판매가 중지됐거나 잔액이 모자라도 같다. 내용이 다르면 409, 다른 고객의 키면 403이다. 거절된 요청의 키는 쓴 것으로 보지 않는다.

금리, 개월 수, 중도해지 규칙은 가입할 때의 값으로 계약에 고정된다.

### API-019 GET /customers/{customerId}/contracts

목록 조회 공통 규칙을 따른다. 필드만 봐서 알 수 없는 것만 적는다.

- `receivableAmount`: 앞으로 받을 세후 총액이다. 이미 받았거나 지급을 보류했으면 null이다.
- `payoutIssue`: `ON_HOLD`는 가입금이 빠진 기록이 없어 지급을 보류한 계약, `UNPAID`는 만기가 지났지만 받지 못한 계약이다.
- `payout`: 돈을 돌려준 내역이다. 이 기록이 생기기 전에 지급한 계약이면 null이다. 금액을 지어내지 않는다.

### API-049 GET /customers/{customerId}/contracts/unpaid

받지 못한 돈이 있는 계약만 API-019와 같은 모양으로 준다. 목록의 뒤쪽 쪽에 있어도 처음 화면에서 알리려고 따로 둔다. 지급을 보류한 계약은 들어가지 않는다.

### API-046 GET /contracts/{contractNumber}/termination

지금 해지하면 받을 금액(맡긴 날수, 적용 금리, 세전 이자, 소득세, 지방소득세, 총액)과 만기까지 두면 받을 총액을 준다. 아무것도 바꾸지 않는다. 해지할 수 없는 계약이면 금액 대신 API-047과 같은 오류를 준다.

### API-047 POST /contracts/{contractNumber}/termination

요청 헤더: `X-CSRF-TOKEN`, `Idempotency-Key`(UUID, 필수). 본문은 화면에서 본 총액이다.

```json
{ "expectedTotalAmount": "1008353" }
```

원금과 세후 이자를 가입 계좌에 입금하고 계약을 `TERMINATED`로 바꾼다. 모두 한 트랜잭션이다. 같은 키로 같은 계약과 총액을 다시 보내면 처음 결과를 준다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_004_NOT_FOUND | 404 | 없는 계약이거나 남의 계약 |
| PRD_003_CONTRACT_ENDED | 409 | 이미 끝난 계약 |
| PRD_004_CONTRACT_MATURED | 409 | 만기일이 된 계약. 만기 금액으로 지급된다 |
| PRD_005_PAYOUT_ON_HOLD | 409 | 가입금이 빠진 기록이 없어 지급을 보류함 |
| PRD_006_PAYOUT_AMOUNT_CHANGED | 409 | 보낸 총액이 지금 계산과 다름. 예상을 다시 조회한다 |
| COMMON_005_CONFLICT | 409 | 같은 키로 다른 내용을 보냄 |

가입 계좌가 정지·휴면·해지면 계좌의 오류로 거절한다.

### API-048 POST /contracts/{contractNumber}/unpaid-payout

요청 헤더는 API-047과 같다. 본문은 돈을 받을 본인의 정상 계좌다.

```json
{ "accountNumber": "110-123-456789" }
```

만기 처리됐지만 원금을 받지 못한 계약은 원금을, 만기일이 됐지만 가입 계좌가 해지된 계약은 원금과 세후 이자를 준다. 그 밖의 계약은 `PRD_007_NO_UNPAID_AMOUNT`(409), 보류한 계약은 `PRD_005_PAYOUT_ON_HOLD`(409), 남의 계좌와 없는 계좌는 똑같이 404다. 멱등키의 규칙은 API-047과 같고 비교하는 내용은 계약과 받을 계좌다.

## 8. 운영자 API

| 역할 | 할 수 있는 일 |
|---|---|
| 조회(VIEWER) | 모든 조회, 내 비밀번호 변경 |
| 처리(PROCESSOR) | 조회에 더해 계좌 정지·휴면 전환, 해제 요청·승인·반려·취소, 이상거래 처리 |
| 관리자(ADMIN) | 처리에 더해 운영자 관리 |
| 체험(DEMO) | 가린 값의 조회만. 내 비밀번호도 바꿀 수 없다 |

권한 표에 없는 운영자 경로는 모두 거절한다. 세부 필드는 `contracts/openapi/openapi.yaml`에 있고, 여기에는 필드만 봐서 알 수 없는 규칙을 적는다.

고객 검색, 고객·계좌 상세, 거래내역, 이상거래·해제 요청 목록은 조회할 때마다 `PERSONAL_DATA_VIEWED`를 남긴다. 기록하지 못하면 자료도 주지 않는다.

### API-023 POST /admin/auth/login

요청은 `loginId`(50자 이하)와 `password`(UTF-8 72바이트 이하)다. 성공하면 200과 함께 2.2절의 운영자 쿠키 두 개를 내려주고, 본문에는 `operatorId`, `loginId`, `expiresAt`, `csrfToken`이 있다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 값이 없거나 길이를 넘음. 실패 횟수로 세지 않는다 |
| AUTH_001_INVALID_CREDENTIALS | 401 | 없는 ID, 틀린 비밀번호, 비활성 운영자. 셋을 구분해 알려주지 않는다 |
| AUTH_002_ACCOUNT_LOCKED | 423 | 5회 연속 실패 뒤 30분. 없는 ID도 똑같이 잠긴다 |

### API-024 POST /admin/auth/logout

204. 운영자 쿠키 두 개를 만료시키고 그 운영자에게 발급된 토큰을 모두 무효로 한다. 체험은 여럿이 함께 쓰므로 자기 쿠키만 지운다.

### API-033 POST /admin/auth/demo-login

본문 없이 체험 쿠키 30분을 준다. 설정이 꺼져 있으면 404이고, 이미 준 체험 쿠키도 401이 된다. 전체 합쳐 로그인은 1분 60회, 체험 조회는 1분 300회를 넘으면 429(COMMON_010)다.

체험 응답에서 이름은 첫 글자, 로그인ID는 앞 2자, 계좌번호와 전화번호는 끝 4자리, 생년월일은 연도만 보인다. 주소·직업·메모·사유와 감사로그 상세는 주지 않는다. 검색어가 있는 고객 검색과 행위자·대상·요청 번호를 지정한 감사로그 조회는 403이다. 값을 하나씩 넣어 보며 가린 값을 알아내는 것을 막는다.

### API-034 GET /admin/me, POST /admin/me/password

내 번호, 아이디, 역할, 비밀번호 변경 필요 여부를 준다. 비밀번호를 바꾸면 기존 토큰을 모두 폐기하므로 다시 로그인해야 한다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 새 비밀번호가 12자 미만, 72바이트 초과, 지금과 같음 |
| AUTH_008_CURRENT_PASSWORD_MISMATCH | 400 | 현재 비밀번호가 틀림. 로그인 실패와 같은 횟수로 센다 |
| AUTH_002_ACCOUNT_LOCKED | 423 | 잠긴 상태 |

### API-035 운영자 관리

`GET·POST /admin/operators`, `PATCH /admin/operators/{operatorId}/role`, `PATCH …/status`, `POST …/password-reset`. 관리자만 쓴다. 추가하거나 초기화하면 본인이 임시 비밀번호를 바꿀 때까지 다른 요청이 403(AUTH_007)이다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 비밀번호 길이, 체험 역할 지정, 체험 계정의 변경 |
| ACC_011_DUPLICATE_LOGIN_ID | 409 | 이미 있는 아이디 |
| COMMON_005_CONFLICT | 409 | 자기 자신의 역할·상태 변경이나 초기화(그래서 관리자는 항상 한 명 이상 남는다), 이미 그 역할이거나 그 상태 |

### API-036 GET /admin/summary

미확인 이상거래, 승인을 기다리는 해제 요청, 정지된 계좌의 건수다. `failedBatchJobs`는 마지막 실행이 실패하거나 중단된 잡의 수, `reconciliation`은 마지막 원장 대사의 상태(`OK`, `PROBLEM`, `NO_RECORD`), `dailyClosing`은 일마감의 상태다. 막힌 날이 있으면 `BLOCKED`, 어제까지 마감하지 않은 날이 있으면 `BEHIND`, 아니면 `OK`다.

### API-037 POST /admin/customers/search

`searchType`은 고객번호·로그인ID·계좌번호(정확히 일치)와 이름(앞부분, 2자 이상)이다. 검색어가 없으면 최근 가입순이다. 이름과 계좌번호가 접속 기록의 주소에 남지 않게 GET 대신 본문으로 받는다. 전화번호는 암호화돼 있어 찾을 수 없다.

### API-038 GET /admin/customers/{customerId}

연락처·주소·등급 이력·계좌 목록을 준다. 주민등록번호는 가린 형태로도 주지 않는다.

### API-039 GET /admin/accounts/{accountId}, /admin/accounts/{accountId}/transactions

거래내역은 고객 화면과 달리 인증 대기와 취소된 이체도 양쪽 계좌에서 보인다.

### API-040 해제 요청

`POST /admin/accounts/{accountId}/release-requests`로 요청하고(`reason` 1~200자), `GET /admin/release-requests?status=`로 찾고, `POST /admin/release-requests/{id}/approve·reject·cancel`로 처리한다. 반려는 사유가 필요하고 취소는 요청한 사람만 한다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| ACC_016_SELF_APPROVAL_NOT_ALLOWED | 403 | 요청한 사람이 승인 |
| ACC_007_INVALID_STATUS_TRANSITION | 409 | 정지·휴면이 아닌 계좌 |
| COMMON_005_CONFLICT | 409 | 이미 대기 중인 요청이 있음, 이미 처리된 요청, 요청한 사람이 더는 처리 권한이 없음(이때 요청을 닫는다) |

### API-020 GET /admin/audit-logs

쿼리 파라미터: `eventType`, `actorType`, `actorId`, `targetType`, `targetId`, `requestId`, `from`, `to`, `cursor`, `size`. 기간을 생략하면 최근 7일이고 최대 92일이다.

응답 원소 예시:
```json
{
  "logId": 88213,
  "eventType": "ACCOUNT_STATUS_CHANGED",
  "actorType": "OPERATOR",
  "actorId": "7",
  "targetType": "ACCOUNT",
  "targetId": "45",
  "detail": { "previousStatus": "ACTIVE", "newStatus": "SUSPENDED", "reason": "도난 신고" },
  "occurredAt": "2027-01-01T11:00:00+09:00",
  "requestId": "7b7f9b17-9325-4789-999a-8298d59f95c7"
}
```

`requestId`는 응답 헤더 `X-Request-Id`와 같은 값이라, 고객이 알려준 번호로 그 요청이 한 일을 찾을 수 있다. 이벤트 종류는 ADR 0019에 있다.

### API-021 GET /admin/ctr-reports

쿼리 파라미터: `from`, `to`(거래일, 생략하면 전체), `cursor`, `size`. 배치가 적재한 판별 결과를 거래일의 최신순으로 준다. 실제 보고 기관에는 보내지 않는다. 체험 계정에는 이름과 계좌번호를 가려 준다.

### API-022 GET /admin/suspicious-transactions

쿼리 파라미터: `ruleType`, `status`, `from`, `to`, `cursor`, `size`. 오래된 미확인 건이 숨지 않게 기간을 생략하면 전체다. 탐지 규칙은 단일 거래 임계금액 초과, 짧은 시간 내 반복 이체, 심야 고액 이체다.

### API-041 POST /admin/suspicious-transactions/{id}/assign, /conclude

맡으면 누른 사람이 담당자가 된다. 결론은 `result`(`CLEARED`, `CONFIRMED`)와 `memo`(1~500자)이고 담당자나 관리자만 낸다. 그 밖의 처리 역할은 403, 이미 맡았거나 결론이 난 건은 409(COMMON_005)다. 결론을 내도 계좌 상태는 바뀌지 않는다.

### API-042 GET /admin/batch/jobs, /admin/batch/executions

잡마다 마지막 실행과 마지막 성공을 준다. 이력은 `job`, `cursor`, `size`를 받는다. 실패 이유는 예외 종류만 주고 메시지는 값이 섞일 수 있어 주지 않는다.

| 상태 | 뜻 |
|---|---|
| RUNNING, STALLED | 실행 중, 시작한 지 30분이 넘도록 끝나지 않음 |
| SUCCEEDED, FAILED | 성공, 실패 |
| ABANDONED | 서버가 꺼져 끊긴 실행을 부팅 때 정리함 |
| NOT_CHECKED | 성공으로 끝났지만 할 일을 건너뜀. 마지막 성공으로 세지 않는다 |

### API-043 GET /admin/reconciliations, /admin/reconciliations/{reconciliationId}

확인한 계좌와 어긋난 계좌의 수, 이체의 차변·대변·미반영 입금 합, 오래 반영되지 않은 입금 수를 준다. 상세는 어긋난 계좌를 최대 100건 준다. `generalLedger`는 은행 쪽 기록의 검사로, 항목마다 비교한 두 값과 일치 여부를 준다. 검사하지 않던 때의 기록이면 `null`이다.

### API-045 GET /admin/daily-closings, /{closingId}, /{closingId}/accounts/{account}/entries

목록은 최신순이고 `cursor`, `size`를 받는다. 적용한 날에는 기초잔액(`OPENING`)과 마감(`DAILY`)이 같은 날짜로 있어 날짜가 아니라 번호로 찾는다.

일계표는 계정별 앞 잔액·차변·대변·잔액과, 막힌 날의 어긋난 거래, 늦게 들어온 기록을 준다(각 최대 100건, 전체 수는 따로). 막힌 날의 금액은 확정된 값이 아니다.

계정 내역은 그 마감에 들어간 기록을 최신순으로 준다. 더한 값이 일계표의 차변·대변과 같다. 기초잔액과 막힌 날은 빈 목록이다. 계좌번호와 이름은 어느 역할에도 주지 않는다. 장부를 바꾸는 API는 없다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 번호·계정·커서의 형식 |
| COMMON_004_NOT_FOUND | 404 | 없는 번호 |

### API-044 POST /admin/server-logs/search

본문: `source`(SERVER, REQUEST, BATCH, DATABASE), `minimumLevel`(ERROR, WARN), `requestId`, `keyword`(1~100자), `from`, `to`, `cursor`, `size`(최대 100, 기본 50). 기간을 생략하면 최근 1시간이고 최대 24시간이다. 검색어에 고객의 값이 들 수 있어 주소에 남지 않게 본문으로 받는다.

고객의 값으로 보이는 글자는 가려서 준다. 검색할 때마다 `PERSONAL_DATA_VIEWED`를 남기고 검색어는 남기지 않는다.

| 코드 | HTTP 상태 | 설명 |
|---|---|---|
| COMMON_001_VALIDATION_FAILED | 400 | 24시간을 넘거나 거꾸로 된 기간, 검색어 길이 |
| COMMON_010_TOO_MANY_REQUESTS | 429 | 이미 2건이 검색 중 |
| COMMON_011_SERVICE_UNAVAILABLE | 503 | 로그 저장소가 꺼졌거나 5초 안에 답하지 않음 |

## 9. 요청/응답 스키마와 ERD의 매핑

이 절의 모든 JSON 필드명은 ERD 문서의 컬럼과 1대1로 대응하되 표기 규칙만 카멜케이스로 바뀐다. 예를 들어 ERD의 `resident_reg_no_encrypted`, `resident_reg_no_hash`는 API 응답에 그대로 노출하지 않고, 응답 시점에는 마스킹된 `residentRegNo`(뒷자리 마스킹)만 반환한다. 원문 암호화 컬럼과 해시 컬럼은 서버 내부 조회 및 중복 확인 용도로만 쓰이고 API 계약에는 등장하지 않는다.

예외가 있다. `availableBalance`는 컬럼이 아니라 `current_balance_cache`에서 `hold_amount`를 뺀 파생값이다.

## 10. Springdoc OpenAPI 연동 메모

이 문서의 명세는 실제 구현 시 Springdoc OpenAPI 어노테이션(`@Operation`, `@ApiResponse`, `@Schema`)으로 코드에 반영하고, `/v3/api-docs`와 Swagger UI로 자동 노출한다. 이 문서는 코드 작성 전 설계 단계의 명세이며, 구현 이후에는 Swagger UI가 실행 가능한 API 문서로서 이 문서를 대체하거나 보완하는 역할을 한다.

코드에서 생성된 명세는 `contracts/openapi/openapi.yaml`로 덤프해 저장소에 커밋한다. 원본은 코드이고 이 파일은 스냅샷이며, 검증 파이프라인이 둘의 동일성을 확인해 명세를 커밋하지 않고 계약을 바꾸는 것을 막는다. 상세 흐름은 폴더구조 문서 6절에 있다.
