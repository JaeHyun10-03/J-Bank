# 개편 뒤 화면의 검사 결과

- 명령: `node .claude/tasks/customer-screens/check-screens.js`
- 환경: 로컬 PostgreSQL·Redis, 백엔드(local,seed), 프론트 프로덕션 빌드, Chromium. 첫 실행은 코드 커밋 `9ebe3cc`
- 중간 실패 1건: 예약이 20건을 넘자 정상으로 나온 "더 보기"가 조작 요소 목록에 없어 "예약 목록"이 실패했다(통과 50, 실패 1). 화면이 아니라 검사 목록을 고쳤다.

```
ok   가입 이름
ok   시작
ok   가입 주민등록번호
ok   가입 휴대폰번호
ok   로그인 아이디
ok   로그인 간편비밀번호
ok   가입 인증번호
ok   가입 간편비밀번호
ok   계좌개설
ok   홈
ok   EDD
ok   로그인 잠김
ok   계좌상세
ok   입금 금액
ok   출금 금액
ok   입금 확인
ok   출금 확인
ok   가져오기
ok   계좌해지
ok   송금 받는 계좌
ok   송금 금액
ok   송금 확인
ok   송금 인증번호
ok   송금 완료
ok   내역 탭
ok   계좌별 내역
ok   예약 목록
ok   예약 상세
ok   예약 등록 출금계좌
ok   예약 등록 받는 계좌
ok   예약 등록 금액
ok   예약 등록 날짜
ok   전체
ok   예약 등록 확인
ok   상품 목록
ok   상품 상세
ok   상품 가입 계좌
ok   상품 가입 금액
ok   가입상품
ok   주소 /benefits
ok   주소 /services
ok   주소 /menu/settings
ok   주소 /products/credit-loan
ok   주소 /products/one-checkcard
ok   주소 /products/j-kids-account
ok   주소 /signup/pin
ok   주소 /products/credit-loan/subscribe
ok   주소 /signup/otp
ok   키보드 가입
ok   키보드 송금
ok   화면 코드에 색 16진수 없음

통과 51, 실패 0 (32초)
```

검증 1회차 지적을 고쳐 화면 코드가 바뀐 뒤 다시 실행: 통과 51, 실패 0.

## 검증 2회차 지적을 고친 뒤 다시 실행

코드 커밋 `5719e82`, 2026-12-25 01:42:56 KST.

```
ok   시작
ok   가입 이름
ok   가입 주민등록번호
ok   가입 휴대폰번호
ok   로그인 아이디
ok   로그인 간편비밀번호
ok   가입 인증번호
ok   가입 간편비밀번호
ok   계좌개설
ok   홈
ok   EDD
ok   로그인 잠김
ok   입금 금액
ok   계좌상세
ok   출금 금액
ok   입금 확인
ok   출금 확인
ok   가져오기
ok   계좌해지
ok   송금 받는 계좌
ok   송금 금액
ok   송금 확인
ok   송금 인증번호
ok   송금 완료
ok   내역 탭
ok   계좌별 내역
ok   예약 목록
ok   예약 상세
ok   예약 등록 출금계좌
ok   예약 등록 받는 계좌
ok   예약 등록 금액
ok   예약 등록 날짜
ok   전체
ok   예약 등록 확인
ok   상품 목록
ok   상품 상세
ok   상품 가입 계좌
ok   상품 가입 금액
ok   가입상품
ok   주소 /benefits
ok   주소 /services
ok   주소 /menu/settings
ok   주소 /products/credit-loan
ok   주소 /products/one-checkcard
ok   주소 /products/j-kids-account
ok   주소 /products/credit-loan/subscribe
ok   주소 /signup/pin
ok   주소 /signup/otp
ok   키보드 가입
ok   키보드 송금
ok   화면 코드에 색 16진수 없음

통과 51, 실패 0 (30초)
```
