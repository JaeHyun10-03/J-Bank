# 수정 전 화면의 검사 결과

화면을 고치기 전(커밋 `ffd46b9`)에 새 검사를 그대로 돌린 기록이다. 검사가 실제 결함을 잡는지 확인하기 위해 남긴다.

- 명령: `node .claude/tasks/customer-screens/check-screens.js`
- 환경: 로컬 PostgreSQL·Redis, 백엔드(local,seed), 프론트 프로덕션 빌드, Chromium
- "열 수 없음"은 새 화면의 이름표를 기준으로 조작하기 때문에 나온 실패다. 모양 결함의 증거로 쓰지 않는다. 그중 가입 두 화면은 옛 이름표로 따로 열어 아래와 같이 쟀다.

- 가입 휴대폰번호: 문서 폭 501px / 화면 393px
- 가입 인증번호: 문서 폭 468px / 화면 393px
- 아무 인증번호(999999)나 넣어도 다음 단계로 넘어감

```text
FAIL 가입 이름
       - 있어야 할 조작 요소 없음: 뒤로가기
       - 대비 부족: "이름" 2.01
       - 입력칸 "이름" 모양 다름: 높이 68, 모서리 16px
       - 제목(h1) "이름을 입력해주세요" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 시작
       - 주요 버튼 색 다름: rgb(4, 20, 167)
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 가입 주민등록번호
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 가입 휴대폰번호
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 가입 인증번호
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 가입 간편비밀번호
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 로그인 간편비밀번호
       - 목록에 없는 조작 요소: (이름 없음)
       - 있어야 할 조작 요소 없음: 뒤로가기, 지우기
       - 이름을 읽을 수 없는 버튼 2개
       - 대비 부족: "비밀번호 재설정" 3.04, "다른 방법으로 로그인" 3.04, "재배열" 4.35
       - 제목(h1) "간편비밀번호" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 로그인 아이디
       - 있어야 할 조작 요소 없음: 뒤로가기
       - 주요 버튼 모양 다름: 높이 32, 모서리 10px
       - 주요 버튼 색 다름: oklch(0.205 0 0)
       - 입력칸 "로그인ID" 모양 다름: 높이 32, 모서리 10px
       - 입력칸 "비밀번호" 모양 다름: 높이 32, 모서리 10px
       - 제목(h1) "로그인" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 로그인 잠김
       - 열 수 없음: locator.waitFor: Error: strict mode violation: getByText('계정이 잠겼습니다') resolved to 2 elements:
FAIL 홈
       - 목록에 없는 조작 요소: 로그아웃, (이름 없음), 혜택, 서비스
       - 있어야 할 조작 요소 없음: 계좌번호 복사, 예약·자동이체, 내 가입상품, 내역
       - 이름을 읽을 수 없는 버튼 1개
       - 버튼이 아닌데 누를 수 있어 보임: svg(lucide lucide-bell size-[24px] text-[#19), svg(lucide lucide-ellipsis-vertical size-[16), svg(lucide lucide-chevron-right size-[10px]), svg(lucide lucide-bell size-[20px] text-[#8b), svg(lucide lucide-chevron-right size-[18px] )
       - 대비 부족: "로그아웃" 2.68, "가져오기" 4.19, "이체하기" 4.19, "편집" 3.03, "새로워진 제이뱅크 홈" 2.11 외 7개
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 계좌개설
       - 있어야 할 조작 요소 없음: 뒤로가기
       - 주요 버튼 모양 다름: 높이 49, 모서리 10px
       - 주요 버튼 색 다름: rgb(66, 98, 255)
       - 제목(h1) "계좌개설" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL EDD
       - 목록에 없는 조작 요소: 거래목적 상세
       - 있어야 할 조작 요소 없음: 뒤로가기, 거래목적
       - 주요 버튼 모양 다름: 높이 32, 모서리 10px
       - 주요 버튼 색 다름: oklch(0.205 0 0)
       - 입력칸 "거래목적 상세" 모양 다름: 높이 32, 모서리 10px
       - 입력칸 "자금원천" 모양 다름: 높이 32, 모서리 10px
       - 입력칸 "증빙자료 참조번호" 모양 다름: 높이 32, 모서리 10px
       - 제목(h1) "추가 확인이 필요해요" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 계좌상세
       - 목록에 없는 조작 요소: 거래내역 조회
       - 있어야 할 조작 요소 없음: 거래내역
       - 대비 부족: "정상" 4.07, "개설일" 3.04, "2026. 12. 24. 오전 6:1" 3.04, "거래내역 조회" 4.19, "입금" 4.19 외 3개
       - 뒤로가기 버튼 높이 28
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 입금 금액
       - 393px 하단 버튼 "다음" 화면 밖(아래 14px)
       - 목록에 없는 조작 요소: (이름 없음)
       - 있어야 할 조작 요소 없음: 지우기
       - 이름을 읽을 수 없는 버튼 1개
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "얼마를 입금할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 입금 확인
       - 대비 부족: "입금 계좌" 4.38, "입금액" 4.38
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "N원을 입금할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 출금 금액
       - 393px 하단 버튼 "다음" 화면 밖(아래 14px)
       - 목록에 없는 조작 요소: (이름 없음)
       - 있어야 할 조작 요소 없음: 지우기
       - 이름을 읽을 수 없는 버튼 1개
       - 대비 부족: "출금 가능금액" 3.03
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "얼마를 출금할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 출금 확인
       - 대비 부족: "출금 계좌" 4.38, "출금액" 4.38
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "N원을 출금할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 가져오기
       - 393px 하단 버튼 "가져오기" 화면 밖(아래 2px)
       - 목록에 없는 조작 요소: 계좌를 선택해주세요, 금액 0 원
       - 있어야 할 조작 요소 없음: /^가져올 통장/, /^가져올 금액/
       - 버튼이 아닌데 누를 수 있어 보임: svg(lucide lucide-zap size-[24px] text-[#335), svg(lucide lucide-chevron-right size-[18px] )
       - 대비 부족: "잔액" 3.04, "N원" 3.04, "계좌를 선택해주세요" 2.01, "금액" 2.01, "0" 2.01
       - 뒤로가기 버튼 높이 24
       - 제목(h1) "얼마를 가져올까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 계좌해지
       - 393px 하단 버튼 "계좌해지" 화면 밖(아래 14px)
       - 대비 부족: "잔액과 지급정지 금액이 모두 N원이고" 3.03, "계좌해지" 3.71
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "계좌해지" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 송금 받는 계좌
       - 393px 하단 버튼 "다음" 없음
       - 목록에 없는 조작 요소: 계좌번호 입력, 입출금통장 계좌번호
       - 있어야 할 조작 요소 없음: 받는 계좌번호, /^최근 /, /^입출금통장 계좌번호 .*N원$/, 다음
       - 대비 부족: "계좌번호" 3.03, "계좌번호 입력" 2.00
       - 입력칸 "계좌번호 입력" 모양 다름: 높이 66, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "어디로 보낼까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
       - 글자 200%에서 하단 버튼 "다음" 없음
       - 390px 하단 버튼 "다음" 없음
FAIL 송금 금액
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 송금 확인
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 송금 인증번호
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 내역 탭
       - 있어야 할 조작 요소 없음: 계좌, 거래 종류, 시작일, 종료일, 홈, 상품, 내역, 전체
       - 제목(h1) "내역" 없음: 404
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 송금 완료
       - 열 수 없음: locator.pressSequentially: Timeout 8000ms exceeded.
FAIL 계좌별 내역
       - 목록에 없는 조작 요소: (이름 없음), 이전, 다음
       - 있어야 할 조작 요소 없음: 거래 종류, 시작일, 종료일
       - 이름을 읽을 수 없는 버튼 3개
       - 대비 부족: "~" 3.04, "-" 3.04, "2026. 12. 24. 오후 3:0" 3.04, "취소됨" 3.71, "2026. 12. 24. 오전 7:4" 3.04 외 4개
       - 입력칸 "" 모양 다름: 높이 35, 모서리 10px
       - 입력칸 "" 모양 다름: 높이 40, 모서리 10px
       - 입력칸 "" 모양 다름: 높이 40, 모서리 10px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "거래내역" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 예약 목록
       - 393px 하단 버튼 "예약·자동이체 등록하기" 없음
       - 있어야 할 조작 요소 없음: 뒤로가기, /^이영희님에게 /, 예약·자동이체 등록하기
       - 제목(h1) "예약·자동이체" 없음: 404
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
       - 글자 200%에서 하단 버튼 "예약·자동이체 등록하기" 없음
       - 390px 하단 버튼 "예약·자동이체 등록하기" 없음
FAIL 예약 상세
       - 393px 하단 버튼 "예약 취소하기" 없음
       - 있어야 할 조작 요소 없음: 뒤로가기, 예약 취소하기
       - 제목(h1) "이영희님에게 N원" 없음: 404
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
       - 글자 200%에서 하단 버튼 "예약 취소하기" 없음
       - 390px 하단 버튼 "예약 취소하기" 없음
FAIL 예약 등록 출금계좌
       - 있어야 할 조작 요소 없음: 뒤로가기, 취소, /^입출금통장 계좌번호 .*N원$/
       - 제목(h1) "어느 계좌에서 보낼까요?" 없음: 404
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 예약 등록 받는 계좌
       - 열 수 없음: locator.click: Timeout 8000ms exceeded.
FAIL 예약 등록 금액
       - 열 수 없음: locator.click: Timeout 8000ms exceeded.
FAIL 전체
       - 목록에 없는 조작 요소: 설정, 혜택, 서비스
       - 있어야 할 조작 요소 없음: 이체하기, 가져오기, 예약·자동이체, 거래내역, 계좌 개설, 예적금 상품, 내 가입상품, 로그아웃, 내역
       - 버튼이 아닌데 누를 수 있어 보임: svg(lucide lucide-search size-[18px] text-[#), svg(lucide lucide-chevron-right size-[18px] ), svg(lucide lucide-circle-plus size-[24px] te)
       - 대비 부족: "메뉴 검색" 2.00, "내 계좌·타행 이체" 3.03, "연락처로 바로 보내기" 3.03, "카드 없이 QR 출금" 3.03, "생활통장·J박스" 3.03 외 5개
       - 제목(h1) "전체" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 예약 등록 날짜
       - 열 수 없음: locator.click: Timeout 8000ms exceeded.
FAIL 예약 등록 확인
       - 열 수 없음: locator.click: Timeout 8000ms exceeded.
FAIL 상품 목록
       - 목록에 없는 조작 요소: 예적금, 대출, 카드, 혜택, 서비스
       - 있어야 할 조작 요소 없음: 내 가입상품, 내역
       - 대비 부족: "대출" 4.07, "카드" 4.07, "매달 이자가 굴러오는 적금" 3.03, "연" 3.03, "(" 2.00 외 8개
       - 제목(h1) "상품" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 상품 상세
       - 393px 하단 버튼 "가입하기" 없음
       - 목록에 없는 조작 요소: 상품상세, 금리안내, 이용안내, 약관 및 상품설명서, 농장 만들기
       - 있어야 할 조작 요소 없음: 가입하기
       - 버튼이 아닌데 누를 수 있어 보임: img(size-[28px])
       - 대비 부족: "이자 수확하고, 다시 심어 내 돈을 " 3.04, "₩" 2.78, "금리(1년,세전)" 3.04, "납입금" 3.04, "6개월, 12개월" 3.04 외 9개
       - 뒤로가기 버튼 높이 26
       - 제목(h1) "J팜 농장" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
       - 글자 200%에서 하단 버튼 "가입하기" 없음
       - 390px 하단 버튼 "가입하기" 없음
FAIL 상품 가입 계좌
       - 목록에 없는 조작 요소: 입출금통장 계좌번호
       - 있어야 할 조작 요소 없음: 취소, /^입출금통장 계좌번호 .*N원$/
       - 대비 부족: "출금계좌를 선택해주세요" 3.03, "계좌번호" 3.03
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "어느 계좌에서 가입할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 상품 가입 금액
       - 393px 하단 버튼 "가입하기" 화면 밖(아래 14px)
       - 목록에 없는 조작 요소: (이름 없음)
       - 있어야 할 조작 요소 없음: 지우기
       - 이름을 읽을 수 없는 버튼 1개
       - 대비 부족: "최소 가입금액" 3.04
       - 주요 버튼 모양 다름: 높이 60, 모서리 14px
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "얼마를 가입할까요?" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 가입상품
       - 대비 부족: "가입중" 3.03, "계약번호" 3.03, "1" 3.03, "가입일" 2.00, "2026. 12. 24. 오전 6:1" 2.00 외 12개
       - 뒤로가기 버튼 높이 28
       - 제목(h1) "내 가입상품" 없음: h1 없음
       - 브라우저 글자 크기를 200%로 해도 글자가 커지지 않음
FAIL 주소 /benefits
       - /(으)로 가야 하는데 /benefits
FAIL 주소 /services
       - /(으)로 가야 하는데 /services
FAIL 주소 /menu/settings
       - /menu(으)로 가야 하는데 /menu/settings
FAIL 주소 /products/credit-loan
       - /products(으)로 가야 하는데 /products/credit-loan
FAIL 주소 /products/one-checkcard
       - /products(으)로 가야 하는데 /products/one-checkcard
FAIL 주소 /products/j-kids-account
       - /products(으)로 가야 하는데 /products/j-kids-account
FAIL 주소 /products/credit-loan/subscribe
       - /products(으)로 가야 하는데 /products/credit-loan/subscribe
ok   주소 /signup/pin
ok   주소 /signup/otp
FAIL 키보드 가입
       - 열 수 없음: Tab으로 "이름"에 갈 수 없음
FAIL 키보드 송금
       - 열 수 없음: Tab으로 "받는 계좌번호"에 갈 수 없음
FAIL 화면 코드에 색 16진수 없음
       - app/accounts/[accountId]/close/page.tsx 10개
       - app/accounts/[accountId]/deposit/page.tsx 17개
       - app/accounts/[accountId]/page.tsx 21개
       - app/accounts/[accountId]/pull/page.tsx 58개
       - app/accounts/[accountId]/transactions/page.tsx 20개
       - app/accounts/[accountId]/transfer/confirm/page.tsx 24개
       - app/accounts/[accountId]/transfer/otp/page.tsx 18개
       - app/accounts/[accountId]/transfer/page.tsx 28개
       - app/accounts/[accountId]/withdraw/page.tsx 21개
       - app/accounts/open/page.tsx 7개
       - app/benefits/page.tsx 33개
       - app/contracts/page.tsx 8개
       - app/login/page.tsx 8개
       - app/menu/page.tsx 23개
       - app/menu/settings/page.tsx 26개
       - app/page.tsx 50개
       - app/products/[productCode]/_details/checkcard.tsx 13개
       - app/products/[productCode]/_details/credit-loan.tsx 13개
       - app/products/[productCode]/_details/j-farm.tsx 52개
       - app/products/[productCode]/_details/j-kids-account.tsx 14개
       - app/products/[productCode]/_details/j-kids.tsx 65개
       - app/products/[productCode]/subscribe/page.tsx 24개
       - app/products/page.tsx 24개
       - app/services/page.tsx 26개
       - app/signup/device-done/page.tsx 4개
       - app/signup/name/page.tsx 7개
       - app/signup/onboard/page.tsx 8개
       - app/signup/otp/page.tsx 26개
       - app/signup/permissions/page.tsx 9개
       - app/signup/phone/page.tsx 18개
       - app/signup/pin/page.tsx 8개
       - app/signup/ssn/page.tsx 13개
       - app/welcome/page.tsx 4개
       - components/amount-keypad.tsx 3개
       - components/bottom-tab-bar.tsx 5개
       - components/mobile-nav-bar.tsx 2개
       - components/mobile-screen.tsx 1개
       - components/pin-keypad.tsx 7개
       - components/step-progress.tsx 2개
       - components/transfer-complete-card.tsx 13개

통과 2, 실패 49 (53초)
```
