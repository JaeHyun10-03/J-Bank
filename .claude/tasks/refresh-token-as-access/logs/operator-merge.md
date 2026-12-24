# 운영자 브랜치 임시 병합 확인 (REQ-06)

- 대상: 이 브랜치 aa07969 + `claude/brave-noether-qv7pgm` a102858. 저장소 밖 임시 worktree에서 합쳤고 커밋·push하지 않았다.
- 명령: `apps/jbank-api/gradlew -p apps/jbank-api spotlessApply test` (테스트 JVM 2개 병렬 설정만 임시로 더함), 3분 2초
- 결과: 백엔드 전체 376건 통과, 실패 0, 건너뜀 0

앞선 두 번은 테스트가 시작되기 전에 멈췄다. 1차는 충돌을 풀며 테스트 파일의 닫는 괄호를 빠뜨렸고, 2차는 임시 병렬 설정 파일의 경로가 틀렸다. 제품 코드 문제는 아니었다.

## 충돌과 해결

코드 충돌은 두 파일이다.

- `JwtTokenProvider.java`: `parse`를 지우고 `parseAccessToken`·`parseRefreshToken`을 쓴다. `TOKEN_TYPE_CLAIM`은 하나만 남긴다. 운영자 발급·해석 메서드는 그대로 둔다.
- `JwtTokenProviderTest.java`: 양쪽 테스트를 모두 남긴다. 운영자 토큰 시험의 `parse` 호출은 두 메서드로 바꾼다.

그대로 두면 상수 중복과 없는 메서드 호출로 컴파일이 되지 않아, 모르고 지나갈 수 없다.

## REQ-06을 덮는 테스트

| 확인한 것 | 테스트 |
| --- | --- |
| 운영자 로그인·쿠키 | `OperatorAuthIntegrationTest.환경변수로_만든_최초_운영자가_로그인하면_쿠키_두_개를_약속한_속성으로_받는다` |
| 운영자 로그아웃 | `OperatorAuthIntegrationTest.로그아웃하면_쿠키를_만료시키고_이전_토큰은_거절하며_바로_다시_로그인할_수_있다` |
| 고객 토큰 → 운영자 쿠키 401, 운영자 토큰 → 고객 쿠키 401 | `RoleAccessIntegrationTest.토큰을_다른_쿠키에_넣으면_운영자_경로에서도_401이다` |
| 운영자 토큰으로 재발급해도 같은 번호 고객의 세션 유지 | `RoleAccessIntegrationTest.운영자_토큰으로_재발급을_요청해도_번호가_같은_고객의_갱신_토큰은_유지된다` |
| 표시 없는 기존 고객 토큰 | `RoleAccessIntegrationTest.종류_표시가_없는_기존_고객_토큰도_그대로_쓸_수_있다` |

## 실행 결과(관련 클래스)

```text
ok   TokenTypeIntegrationTest 표시 없는 기존 토큰=false
ok   TokenTypeIntegrationTest 표시 없는 기존 토큰=true
ok   TokenTypeIntegrationTest 표시_없는_기존_갱신_토큰으로_재발급하면_표시_있는_토큰을_받는다()
ok   TokenTypeIntegrationTest 표시 없는 기존 토큰=false
ok   TokenTypeIntegrationTest 표시 없는 기존 토큰=true
ok   TokenTypeIntegrationTest 이미_쓴_갱신_토큰을_다시_쓰면_계열_전체가_폐기된다()
ok   TokenTypeIntegrationTest 표시_없는_기존_인증_토큰은_만료될_때까지_쓸_수_있다()
ok   TokenTypeIntegrationTest token_type=OPERATOR, jti 있음=false
ok   TokenTypeIntegrationTest token_type=OPERATOR, jti 있음=true
ok   TokenTypeIntegrationTest token_type=UNKNOWN, jti 있음=false
ok   TokenTypeIntegrationTest token_type=UNKNOWN, jti 있음=true
ok   TokenTypeIntegrationTest 로그인부터_재발급과_로그아웃까지_그대로_동작한다()
ok   TokenTypeIntegrationTest token_type=OPERATOR, jti 있음=false
ok   TokenTypeIntegrationTest token_type=OPERATOR, jti 있음=true
ok   TokenTypeIntegrationTest token_type=UNKNOWN, jti 있음=false
ok   TokenTypeIntegrationTest token_type=UNKNOWN, jti 있음=true
tests 376 failed 0 skipped 0
ok   RoleAccessIntegrationTest EDD는_본인만_등록하고_심사_주체를_고객으로_남긴다()
ok   RoleAccessIntegrationTest 허용되지_않는_전이는_409이고_감사로그도_남지_않는다()
ok   RoleAccessIntegrationTest 운영자_토큰으로_재발급을_요청해도_번호가_같은_고객의_갱신_토큰은_유지된다()
ok   RoleAccessIntegrationTest 고객_경로는_미인증이면_401이고_번호가_같은_운영자도_거절한다()
ok   RoleAccessIntegrationTest 종류_표시가_없는_기존_고객_토큰도_그대로_쓸_수_있다()
ok   RoleAccessIntegrationTest 운영자가_로그아웃하면_고객_쿠키가_함께_있어도_운영자_경로는_401이고_고객_요청은_된다()
ok   RoleAccessIntegrationTest 토큰을_다른_쿠키에_넣으면_운영자_경로에서도_401이다()
ok   RoleAccessIntegrationTest 운영자는_번호가_같은_고객의_EDD와_이체_인증도_할_수_없다()
ok   RoleAccessIntegrationTest 두_쿠키가_함께_있으면_경로에_맞는_쪽으로_인증한다()
ok   RoleAccessIntegrationTest 운영자가_상태를_바꾸면_감사로그에_그_운영자가_남는다()
ok   RoleAccessIntegrationTest 상태변경은_운영자용_CSRF_쿠키와_헤더가_같아야_한다()
ok   RoleAccessIntegrationTest 고객이_직접_해지하면_감사로그에_그_고객이_남는다()
ok   RoleAccessIntegrationTest 운영자_경로는_미인증_401_고객_403_운영자만_성공한다()
ok   RoleAccessIntegrationTest 경로를_퍼센트_인코딩해도_고객은_운영자_경로에_들어가지_못한다()
ok   RoleAccessIntegrationTest 고객이_로그아웃해도_운영자의_변경_요청은_된다()
ok   OperatorAuthIntegrationTest [1] loginId=, password=password
ok   OperatorAuthIntegrationTest [2] loginId=admin, password=
ok   OperatorAuthIntegrationTest [3] loginId=null, password=password
ok   OperatorAuthIntegrationTest [4] loginId=admin, password=null
ok   OperatorAuthIntegrationTest 네_번_틀린_뒤_성공하면_실패_횟수가_초기화된다()
ok   OperatorAuthIntegrationTest 환경변수로_만든_최초_운영자가_로그인하면_쿠키_두_개를_약속한_속성으로_받는다()
ok   OperatorAuthIntegrationTest [1] idLength=50, passwordLength=72, expected=401
ok   OperatorAuthIntegrationTest [2] idLength=51, passwordLength=72, expected=400
ok   OperatorAuthIntegrationTest [3] idLength=50, passwordLength=73, expected=400
ok   OperatorAuthIntegrationTest 없는_ID와_틀린_비밀번호와_비활성_계정은_같은_응답이고_5회_뒤_똑같이_잠긴다()
ok   OperatorAuthIntegrationTest 로그아웃도_CSRF_쿠키와_헤더가_같아야_한다()
ok   OperatorAuthIntegrationTest 로그아웃하면_쿠키를_만료시키고_이전_토큰은_거절하며_바로_다시_로그인할_수_있다()
ok   OperatorAuthIntegrationTest 비활성으로_바꾸면_이미_발급된_토큰도_401이다()
ok   OperatorAuthIntegrationTest 운영자_로그인이_잠겨도_로그인ID가_같은_고객은_로그인할_수_있다()
```

## 병합본의 JwtTokenProvider (이 브랜치와의 차이)

```diff
diff --git a/apps/jbank-api/src/main/java/com/jbank/auth/jwt/JwtTokenProvider.java b/apps/jbank-api/src/main/java/com/jbank/auth/jwt/JwtTokenProvider.java
index ad93f2d..7b55a98 100644
--- a/apps/jbank-api/src/main/java/com/jbank/auth/jwt/JwtTokenProvider.java
+++ b/apps/jbank-api/src/main/java/com/jbank/auth/jwt/JwtTokenProvider.java
@@ -13,12 +13,16 @@ import javax.crypto.SecretKey;
 import org.springframework.beans.factory.annotation.Value;
 import org.springframework.stereotype.Component;
 
-/** API설계 2.2절 — 인증 토큰 15분, 갱신 토큰 14일. */
+/** API설계 2.2절 — 고객 인증 토큰 15분, 갱신 토큰 14일. 운영자 토큰은 30분이고 갱신이 없다(ADR 0016). */
 @Component
 public class JwtTokenProvider {
 
   private static final Duration ACCESS_TOKEN_TTL = Duration.ofMinutes(15);
   private static final Duration REFRESH_TOKEN_TTL = Duration.ofDays(14);
+  private static final Duration OPERATOR_TOKEN_TTL = Duration.ofMinutes(30);
+
+  private static final String OPERATOR_TOKEN_TYPE = "OPERATOR";
+  private static final String TOKEN_VERSION_CLAIM = "token_version";
 
   // 두 토큰의 서명 키가 같아, 이 표시로 용도를 구분한다. 운영자 토큰도 같은 클레임에 다른 값을 쓴다(ADR 0017).
   private static final String TOKEN_TYPE_CLAIM = "token_type";
@@ -39,6 +43,10 @@ public class JwtTokenProvider {
     return REFRESH_TOKEN_TTL;
   }
 
+  public Duration getOperatorTokenTtl() {
+    return OPERATOR_TOKEN_TTL;
+  }
+
   public String createAccessToken(Long customerId) {
     Instant now = Instant.now();
     return Jwts.builder()
@@ -90,6 +98,31 @@ public class JwtTokenProvider {
     return claims.get(TOKEN_TYPE_CLAIM) == null && claims.getId() != null;
   }
 
+  public String createOperatorToken(Long operatorId, long tokenVersion) {
+    Instant now = Instant.now();
+    return Jwts.builder()
+        .subject(String.valueOf(operatorId))
+        .claim(TOKEN_TYPE_CLAIM, OPERATOR_TOKEN_TYPE)
+        .claim(TOKEN_VERSION_CLAIM, tokenVersion)
+        .issuedAt(Date.from(now))
+        .expiration(Date.from(now.plus(OPERATOR_TOKEN_TTL)))
+        .signWith(key)
+        .compact();
+  }
+
+  /** 운영자 토큰만 읽는다. 고객 토큰이면 빈 값이다. 로그아웃·비활성 여부는 여기서 알 수 없어 호출자가 DB로 확인한다. */
+  public Optional<OperatorToken> parseOperatorToken(String token) {
+    return parseSigned(token)
+        .filter(claims -> OPERATOR_TOKEN_TYPE.equals(claims.get(TOKEN_TYPE_CLAIM)))
+        .map(
+            claims ->
+                new OperatorToken(
+                    Long.valueOf(claims.getSubject()),
+                    claims.get(TOKEN_VERSION_CLAIM, Long.class)));
+  }
+
+  public record OperatorToken(Long operatorId, long tokenVersion) {}
+
   private Optional<Claims> parseSigned(String token) {
     try {
       return Optional.of(
```
