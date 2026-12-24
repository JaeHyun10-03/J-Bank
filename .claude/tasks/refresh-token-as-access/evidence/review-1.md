# 검토 결과

## 검토 범위

작업 시작 커밋 80543b0부터 00c6249까지. 대상 snapshot: e92f6f840d9195f9f7a070e59c42cd63def27d76df71d7943f3c87f22dea8e48

## 독립 검증 결과

2026-12-24, 결과 리뷰 1/3회차, 호출 식별자 a2588b74dcaefc2e4. 아래는 verifier 응답이다.

**모드 / 작업 / 대상**: 결과 리뷰, refresh-token-as-access, 1/3회차(최초).
- snapshot: `e92f6f840d9195f9f7a070e59c42cd63def27d76df71d7943f3c87f22dea8e48`
- checks.json: HEAD 00c6249, `dirty: false`, 검사 중 변경 없음

**판정**: 통과 권고. 차단·중요 지적 없음, 개선 2건.

### 읽은 자료
- 기준: testing-policy, backend·security·e2e. 적용 ID는 SEC-01·02·04·05, BE-02·03·07·08, E2E-01·04·05·06.
- 작업 문서: task, plan-review, progress, 로그 3종, state.json, checks.json, changes.txt, check-1·5 로그 전문(check-4는 요약 줄만).
- 코드: 변경된 운영 코드 3개와 테스트 3개, `RefreshTokenStore`, `AuthCookieFactory`, ADR 0017, 개발일지, API설계의 토큰 관련 줄.
- JUnit 원본: 이 브랜치와 병합본(임시 worktree).
- 병합본 코드: `JwtTokenProvider`, `RoleAccessIntegrationTest` 전문, `OperatorAuthIntegrationTest` 일부.

### 확인하지 못한 범위
- 테스트는 실행하지 않았다. 실행 사실은 로그와 JUnit XML로만 확인했다.
- git diff와 snapshot 해시는 직접 계산하지 못했다. 변경 목록은 changes.txt, 코드는 현재 파일 기준이다.
- 병합본이 정확히 aa07969 + a102858인지는 `operator-merge.md`의 기술에 의존한다.
- UI 구간은 검증 대상이 아니다. E2E-01은 API 구간만 확인됐다.

### REQ별 판정

| REQ | 판정 | 근거 |
| --- | --- | --- |
| 01 | 충족 | 새 것·표시 없는 것 모두 401 COMMON_002, 대조군 200. 수정 전에는 200이라 104행에서 실패 |
| 02 | 충족 | 401 AUTH_003, Set-Cookie 없음, 이어서 정상 토큰 재발급 200. 수정 전 실패는 116행(후속 재발급) |
| 03 | 충족 | 200·200·200·200·204·401 단언. 인증·갱신 쿠키의 속성과 900/1209600초 단언 |
| 04 | 충족 | 표시 없는 토큰은 제 용도로 200, 만료 시 각각 401. 새 토큰 두 개의 `token_type` 확인 |
| 05 | 충족 | `OPERATOR`·`UNKNOWN` × `jti` 유무 × 쿠키 두 곳, 8건. 재발급 거절 뒤 고객 세션 유지. 단위 테스트는 빈 문자열·숫자·소문자도 거절 |
| 06 | 충족 | 병합본 XML 합계 376건, 실패·오류·건너뜀 0. 병합본 `RoleAccessIntegrationTest` 183행에서 고객 인증 토큰 → `operator_token` 401 단언. 고객 갱신 토큰 거절은 병합본 단위 테스트에서 확인 |
| 07 | 충족 | 재사용 401 뒤 새 갱신 토큰도 401 |

### 그 밖의 확인
- **구현**: 종류를 확인하지 않는 공개 해석 메서드가 없다(`parseSigned`는 private). 호출부는 필터와 `AuthService.refresh` 두 곳뿐이다. 재발급은 종류가 틀리면 Redis에 가기 전에 끝난다.
- **검사**: checks.json의 6개 명령은 실제 검사이고 모두 exit 0, 건너뛴 검사 없음. 백엔드 `test`는 UP-TO-DATE가 아니라 실제로 실행됐다. XML 합계는 312건, 실패 0으로 `after-fix.txt`와 일치한다.
- **최초 실패 보존**: Docker 미기동으로 인한 1차 16건 실패와 병합본의 앞선 두 번 중단이 기록돼 있다.
- **SEC-05**: 읽은 변경 코드에 로그 문이 없고, 응답 DTO는 변경 목록에 없다.

### 개선 제안(완료를 막지 않음)
1. **E2E-05, 단독 실행 근거** (`task.md` 109행)
   - 계획은 "IT 단독, verify 모두 통과"인데, 수정 후 `TokenTypeIntegrationTest`만 따로 돌린 기록이 없다. `progress.md`의 42건은 관련 클래스를 묶어 돌린 결과로 보인다.
   - 개선으로 본 이유: 시험마다 새 고객을 만들고 전용 컨테이너를 쓴다. 수정 전 단독 실행의 실패 13건은 모두 결함 지점에서 났다. 순서가 다른 두 번의 전체 실행(verify, 병합본)도 통과했다. 따라서 순서 의존의 징후는 없다.
   - 권장: `complete` 전에 단독으로 한 번 실행해 결과를 남긴다. 어려우면 위 대체 근거를 review.md에 적는다. verify를 단독 실행이라고 쓰면 안 된다.
2. **SEC-04, `XSRF-TOKEN` 속성** (`TokenTypeIntegrationTest` 281행 부근)
   - 통합 테스트는 `access_token`·`refresh_token`의 속성만 단언한다. `AuthCookieFactory`는 변경 목록에 없어 이번 회귀 위험은 낮다.

### 적용 제외의 타당성
모두 타당하다.
- BE-04: `RefreshTokenStore`의 교체 순서를 바꾸지 않았다.
- BE-01·05·06, SEC-03·06·07·08: 해당 코드·스키마·의존성 변경이 없다.
- E2E-02·03, 프론트: 프론트 코드와 쿠키 계약이 그대로다.
- AI·DevOps·성능: 해당 기능·설정 변경이 없고, 추가된 일은 클레임 비교뿐이다.

### 이전 지적별 상태

| 계획 단계 지적 | 상태 | 근거 |
| --- | --- | --- |
| 1회차 개선 1(사례 분리) | 해결 | 파라미터 사례로 나뉘었고, `jti` 있는 사례는 화이트리스트에 없는 UUID 사용. 로그에 줄 번호 기록 |
| 1회차 개선 2(CSRF·오류 코드) | 해결 | `/refresh`·`/logout`에 CSRF 쿠키와 헤더 전송, 거절마다 오류 코드 단언 |
| 1회차 개선 3(병합본 근거) | 해결 | 메서드명이 적혀 있고 병합본 원문에서 확인. 운영자 로그아웃 포함 |
| 1회차 개선 4(삭제 시점) | 해결 | ADR 0017 36행. 되돌린 경우 14일을 새로 세는 조건 포함 |
| 1회차 개선 5(병합 순서) | 해결 | ADR 0017 "운영자 계정 작업과 합칠 때" |
| 2회차 개선 1(plan-review 문구) | 해결 | 57행에 두 곳을 고쳤다고 기록 |
| 2회차 개선 2(정확한 조건을 ADR에) | 해결 | ADR 0017 36행 |

최종 판정: 통과 권고

## 요구사항별 검증

IT = `TokenTypeIntegrationTest`. 실행 증거는 verify-001의 check-5 로그와 `logs/after-fix.txt`.

| 요구사항 ID | 구현 위치 | 테스트·실행 증거 | 판정 |
| --- | --- | --- | --- |
| REQ-01 | `JwtTokenProvider.parseAccessToken`, `JwtAuthenticationFilter` | IT 갱신_토큰을_인증_쿠키에_넣으면_401이다. 수정 전 실패 `logs/before-fix.txt` | 통과 |
| REQ-02 | `JwtTokenProvider.parseRefreshToken`, `AuthService.refresh` | IT 인증_토큰으로_재발급하면_401이고_기존_세션은_유지된다. 수정 전 실패 `logs/before-fix.txt` | 통과 |
| REQ-03 | `JwtTokenProvider` 발급 메서드 | IT 로그인부터_재발급과_로그아웃까지_그대로_동작한다, `FullFlowIntegrationTest` | 통과 |
| REQ-04 | `isLegacyAccessToken`, `isLegacyRefreshToken` | IT "표시_없는_기존_"으로 시작하는 두 건, `JwtTokenProviderTest` | 통과 |
| REQ-05 | `parseAccessToken`, `parseRefreshToken` | IT "고객용이_아닌_종류"로 시작하는 두 묶음 8건, `JwtTokenProviderTest` | 통과 |
| REQ-06 | 임시 병합본의 `JwtTokenProvider` | 병합본 전체 376건 통과 `logs/operator-merge.md` | 통과 |
| REQ-07 | 기존 `RefreshTokenStore.rotate` 유지 | IT 이미_쓴_갱신_토큰을_다시_쓰면_계열_전체가_폐기된다 | 통과 |

## 지적별 처리

- 개선 1: 같은 코드로 IT만 따로 실행해 16건 모두 통과했다. 결과를 `logs/after-fix.txt`에 추가했다.
- 개선 2: 반영하지 않는다. `XSRF-TOKEN`을 만드는 코드를 이번에 바꾸지 않았다.

## 완료 기준별 근거

통합 테스트 통과(verify-001, 312건), 수정 전 실패 확인, 임시 병합본 전체 통과, verify 6개 검사 통과를 모두 충족했다.

## 성능 테스트 확인

생략했다. 추가된 일은 이미 검증한 토큰의 클레임 비교뿐이고 DB·Redis 호출이 늘지 않는다.

## 발견한 문제

없음.

## 판정과 이유

통과. 모든 요구사항에 구현과 실행 증거가 있고 차단·중요 지적이 없다.

## 확인하지 못한 부분

실제 운영자 브랜치 병합, 배포, 브라우저 화면은 이 작업에서 확인하지 않았다.
