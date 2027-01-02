# J-Bank 코어시스템 화면 플로우차트

## 버전 이력

| 버전 | 일자 | 변경 내용 |
|---|---|---|
| v1.0 | 2026-07-21 | 최초 작성 - Phase 1+2 고객용 화면 전체에 대한 화면 전환 플로우차트 작성 |
| v1.1 | 2026-07-26 | 프로젝트명을 J-Bank로 변경. 인증 플로우의 토큰 저장 노드를 쿠키 기반으로 수정, 출금 가능 금액과 지급정지 개념을 입출금·이체 플로우에 반영 |
| v1.2 | 2026-12-24 | 가입을 실제 휴대폰 인증과 6단계로 바꾸고, 송금에 예금주 확인을 넣고, 예약·자동이체 플로우(8.1절)와 내역·전체 탭을 추가. 동작하지 않던 혜택·서비스·설정 화면 삭제 |
| v1.3 | 2027-01-01 | 어드민 화면(8.2절) 추가, 인증 대기 중 계좌가 정지된 경우 안내 추가 |
| v1.4 | 2027-01-01 | 어드민에 배치 현황·원장 대사, 고액현금거래, 서버 로그 화면과 요약의 경고 추가 |
| v1.5 | 2027-01-02 | 어드민에 일마감·일계표·계정 내역 화면과 막힘 경고, 대사 상세의 은행 쪽 검사 추가 |
| v1.6 | 2027-01-02 | 고객 화면의 PC 여백에 어드민 안내 추가 |
| v1.7 | 2027-01-02 | 상품 가입의 재시도, 계약 화면, 중도해지(7.1절)와 받지 못한 돈 받기(7.2절) 추가 |

## 관련 문서

- J-Bank_요구사항명세서.md
- J-Bank_API설계.md
- J-Bank_프론트엔드기술스택.md

---

## 1. 문서 개요

이 문서는 프론트엔드 화면 설계와 라우팅 구조를 잡기 위한 화면 전환 플로우차트다. API설계.md가 서버 관점에서 "어떤 엔드포인트가 무엇을 주고받는가"를 다뤘다면, 이 문서는 클라이언트 관점에서 "사용자가 어떤 화면에서 어떤 행동을 하면 다음에 어떤 화면으로 가는가"를 다룬다.

범위는 고객용 화면 전체와 운영자 화면(8.2절)이다.

각 다이어그램의 사각형 노드는 화면, 마름모 노드는 서버 응답이나 입력값에 따른 분기, 화살표 라벨은 사용자 행동 또는 API 처리 결과를 의미한다. 각 분기에 표기된 코드(예: `TXN_001`)는 API설계.md에 정의된 에러코드와 동일하므로, 프론트엔드에서 에러 핸들링 로직을 짤 때 이 문서와 API설계.md를 함께 참조하면 된다.

## 2. 전체 화면 구조도

전체 화면이 어떻게 연결되는지 한눈에 보기 위한 사이트맵이다. 세부 분기는 3절 이후 개별 플로우에서 다룬다.

```mermaid
flowchart LR
    Login["로그인 화면"]
    Signup["회원가입 - 이름·주민등록번호·휴대폰 인증·간편비밀번호"]
    EDD["강화된 고객확인 입력"]
    AccountOpen["계좌개설"]
    Home["홈 - 계좌목록"]
    AccountDetail["계좌상세"]
    TxHistory["거래내역 조회"]
    Deposit["입금"]
    Withdraw["출금"]
    TransferInput["이체 - 입력"]
    TransferConfirm["이체 - 확인"]
    Otp["OTP 검증"]
    TransferComplete["이체 완료"]
    ProductList["상품목록"]
    ProductDetail["상품상세"]
    ProductSubscribe["상품가입 신청"]
    MyContracts["내 가입상품"]
    AccountClose["계좌해지"]
    History["내역 탭"]
    Menu["전체 탭 - 모든 메뉴·로그아웃"]
    Pull["가져오기"]
    Schedule["예약·자동이체 목록"]
    ScheduleNew["예약·자동이체 등록"]
    ScheduleDetail["예약 상세 - 회차 결과·취소"]

    Login --> Home
    Login --> Signup
    Signup --> EDD
    Signup --> AccountOpen
    EDD --> AccountOpen
    AccountOpen --> Home
    Home --> AccountDetail
    Home --> ProductList
    Home --> MyContracts
    AccountDetail --> TxHistory
    AccountDetail --> Deposit
    AccountDetail --> Withdraw
    AccountDetail --> TransferInput
    AccountDetail --> AccountClose
    TransferInput --> TransferConfirm
    TransferConfirm --> Otp
    TransferConfirm --> TransferComplete
    Otp --> TransferComplete
    ProductList --> ProductDetail
    ProductDetail --> ProductSubscribe
    ProductSubscribe --> MyContracts
    Home --> History
    Home --> Menu
    Menu --> TransferInput
    Menu --> Pull
    Menu --> Schedule
    Menu --> AccountOpen
    Menu --> MyContracts
    Schedule --> ScheduleNew
    Schedule --> ScheduleDetail
    AccountClose -- "ACC_014" --> Schedule
```

하단 탭은 홈·상품·내역·전체 네 개다. 동작하지 않던 화면의 옛 주소(`/benefits`, `/services`는 홈, `/menu/settings`는 전체)는 새 화면으로 보낸다.

## 3. 앱 진입 및 인증 플로우

앱 실행 시점부터 로그인, 토큰 재발급, 로그아웃까지의 흐름이다. 인증 쿠키의 유효성에 따라 홈으로 바로 진입할지, 조용히 재발급을 시도할지, 로그인 화면으로 보낼지가 갈린다.

```mermaid
flowchart TD
    Start(["앱 실행"]) --> CheckCookie{"인증 쿠키 있음?"}
    CheckCookie -- 없음 --> Login["로그인 화면"]
    CheckCookie -- 있음, 유효 --> Home["홈 화면"]
    CheckCookie -- 있음, 만료 --> Refresh["API-014 토큰 재발급 시도"]
    Refresh --> RefreshOk{"재발급 성공?"}
    RefreshOk -- 성공 --> Home
    RefreshOk -- 실패, 갱신 쿠키도 만료/폐기 --> Login

    Login --> InputCred["아이디/비밀번호 입력"]
    InputCred --> SubmitLogin["API-011 로그인 요청"]
    SubmitLogin --> LoginResult{"인증 결과"}
    LoginResult -- 성공 --> SetCookie["서버가 인증·갱신·위조방지 쿠키 3종 발급"] --> Home
    LoginResult -- "AUTH_001 자격증명 불일치" --> LoginError["에러 메시지 표시, 실패 카운트 증가"]
    LoginError --> LockCheck{"5회 연속 실패?"}
    LockCheck -- 아니오 --> Login
    LockCheck -- 예 --> Locked["계정 잠김 안내 화면"]
    LoginResult -- "AUTH_002 계정 잠김" --> Locked

    Home --> Logout["전체 탭의 로그아웃 버튼"]
    Logout --> SubmitLogout["API-015 로그아웃 요청"] --> ClearCookie["서버가 쿠키 3종 만료 처리"] --> Login
```

프론트엔드 구현 시 참고할 점이 세 가지다.

첫째, 토큰 재발급은 사용자에게 별도 화면을 보여주지 않고 백그라운드에서 조용히 처리해야 한다. 인증 쿠키 만료로 API 호출이 401을 반환하면, 그 시점에 API-014를 자동 호출하고 원래 요청을 재시도하는 인터셉터 패턴으로 구현하는 것이 일반적이다.

둘째, 클라이언트가 토큰 값을 저장하는 단계가 없다는 점이다. 서버가 `Set-Cookie`로 내려주고 브라우저가 보관하며, 인증 쿠키와 갱신 쿠키는 스크립트가 읽을 수 없다. 로그아웃도 로컬 저장소를 비우는 것이 아니라 서버가 쿠키를 만료시키는 방식이다.

셋째, 동시에 여러 요청이 401을 받는 경우를 처리해야 한다. 각 요청이 독립적으로 재발급을 시도하면 갱신 토큰 로테이션 때문에 두 번째 요청 이후가 이미 사용된 토큰을 제출하게 되고, 서버가 이를 탈취로 판단해 토큰 계열 전체를 폐기한다. 재발급 요청을 하나로 합치고 나머지는 그 결과를 기다리게 해야 한다.

## 4. 회원가입 및 계좌개설 플로우

신규 고객이 정보를 입력하는 시점부터 CDD, 필요 시 EDD, 계좌개설까지 이어지는 흐름이다. `eddRequired` 값에 따라 분기하는 지점이 프론트엔드 라우팅에서 가장 신경 써야 할 부분이다.

```mermaid
flowchart TD
    Welcome["시작 화면"] --> Name["1 이름"] --> Ssn["2 주민등록번호 - 생년월일은 여기서 계산"] --> Phone["3 휴대폰번호"]
    Phone --> Issue["API-025 인증번호 발급"]
    Issue -- "COMMON_010 횟수 초과" --> Phone
    Issue -- 성공 --> OtpCheck["4 인증번호 - 데모 설정이면 번호를 화면에 표시"]
    OtpCheck --> Confirm["API-026 확인"]
    Confirm -- "AUTH_004 불일치" --> OtpCheck
    Confirm -- "AUTH_006 만료 또는 5회 오입력" --> Reissue["인증번호 다시 받기"] --> OtpCheck
    Confirm -- 성공 --> Pin["5 간편비밀번호 두 번 입력"]
    Pin --> SubmitSignup["API-001 고객 등록 요청"]
    SubmitSignup --> SignupResult{"처리 결과"}
    SignupResult -- "ACC_001, ACC_011 이미 가입" --> DuplicateNotice["로그인하러 가기"] --> Login["로그인 화면"]
    SignupResult -- "AUTH_006 인증 만료" --> Phone
    SignupResult -- "그 밖의 실패" --> Retry["이유와 다시 시도하기"] --> SubmitSignup
    SignupResult -- "성공, API-011 자동 로그인" --> EddCheck{"eddRequired = true?"}

    EddCheck -- 아니오 --> AccountOpenScreen["6 계좌개설 화면"]
    EddCheck -- 예 --> EddForm["강화된 고객확인 입력 화면 - 거래목적/자금원천/증빙자료 번호"]
    EddForm --> SubmitEdd["API-013 EDD 등록 요청"]
    SubmitEdd --> EddResult{"처리 결과"}
    EddResult -- "ACC_003 소명 불충분" --> EddError["소명자료 부족 안내, 보완 요청"] --> EddForm
    EddResult -- 성공 --> AccountOpenScreen

    AccountOpenScreen --> SubmitAccountOpen["API-002 계좌개설 요청"]
    SubmitAccountOpen --> AccountOpenResult{"처리 결과"}
    AccountOpenResult -- "ACC_005 CDD 미완료" --> AccountOpenError["추가 확인하러 가기"] --> EddForm
    AccountOpenResult -- 성공 --> AccountOpenComplete["계좌개설 완료 화면 - 계좌번호 안내"]
    AccountOpenComplete --> Home["홈 화면"]
```

`ACC_005 CDD 미완료` 분기는 정상 흐름에서는 발생하지 않아야 하지만, 회원가입과 계좌개설 사이에 세션이 끊기거나 다른 기기에서 이어서 진행하는 경우를 대비한 방어적 분기다. 이때는 가입을 다시 시작하지 않고 추가 확인(EDD)으로 바로 보낸다.

입력한 값은 메모리에만 둔다. 주민등록번호와 인증번호가 브라우저 저장소에 남지 않게 하려는 것이고, 대신 새로고침하면 1단계로 돌아간다. 가입이 끝난 뒤에는 뒤로 가도 가입 단계가 열리지 않고 홈으로 간다. 가입 요청이 다시 나가는 것을 막기 위해서다.

## 5. 입출금 플로우

계좌상세 화면에서 입금과 출금으로 각각 진입하는 흐름이다. 둘 다 `Idempotency-Key`를 프론트엔드에서 요청 시점에 자동 생성해 헤더에 실어야 한다는 점이 공통이다.

```mermaid
flowchart TD
    AccountDetail["계좌상세 화면 - 잔액/출금 가능 금액 표시"] --> DepositBtn["입금 버튼"]
    AccountDetail --> WithdrawBtn["출금 버튼"]

    DepositBtn --> DepositForm["입금 금액 입력 화면"]
    DepositForm --> SubmitDeposit["API-006 입금 요청, Idempotency-Key 자동생성"]
    SubmitDeposit --> DepositResult{"처리 결과"}
    DepositResult -- "COMMON_001 형식 오류" --> DepositError["금액 입력 오류 표시"] --> DepositForm
    DepositResult -- 성공 --> DepositComplete["입금 완료 화면 - 변경된 잔액 표시"] --> AccountDetail

    WithdrawBtn --> WithdrawForm["출금 금액 입력 화면 - 출금 가능 금액 안내"]
    WithdrawForm --> SubmitWithdraw["API-007 출금 요청, Idempotency-Key 자동생성"]
    SubmitWithdraw --> WithdrawResult{"처리 결과"}
    WithdrawResult -- "TXN_001 출금 가능 금액 초과" --> InsufficientError["출금 가능 금액 안내, 지급정지 금액이 있으면 함께 표시"] --> WithdrawForm
    WithdrawResult -- "ACC_009 계좌 상태 이상" --> StatusError["정지/해지 계좌 안내"] --> AccountDetail
    WithdrawResult -- 성공 --> WithdrawComplete["출금 완료 화면 - 변경된 잔액 표시"] --> AccountDetail
```

`Idempotency-Key`는 화면 진입 시점이 아니라 실제 제출 버튼을 누르는 시점에 생성해야 한다. 화면 진입 시점에 미리 만들어두면, 사용자가 금액을 여러 번 고쳐 입력한 뒤 제출해도 같은 키가 재사용되어 최초 입력값 기준으로 멱등 처리가 꼬일 수 있다.

출금 거절 안내에는 잔액이 아니라 출금 가능 금액을 기준으로 써야 한다. 2차 인증 대기 중인 이체가 있으면 잔액은 그대로인데 출금 가능 금액만 줄어들기 때문에, 잔액만 보여주면 사용자가 "잔액이 충분한데 왜 거절되는가"를 이해할 수 없다. 두 값이 다를 때만 지급정지된 금액을 함께 노출한다.

## 6. 계좌이체 플로우

가장 복잡한 흐름이다. 입력값 자체 검증, 출금 가능 금액과 상대계좌 상태에 따른 분기, 그리고 임계금액 초과 시 OTP 화면으로 빠지는 분기까지 세 단계의 분기가 겹쳐 있다.

```mermaid
flowchart TD
    AccountDetail["계좌상세 화면"] --> TransferBtn["이체 버튼"]
    TransferBtn --> TransferInput["이체 입력 화면 - 받는 계좌(최근 보낸 계좌에서 고르기)/금액"]
    TransferInput --> InputValidate{"입력값 검증"}
    InputValidate -- "TXN_002 동일 계좌" --> SameAccountError["동일 계좌 이체 불가 안내"] --> TransferInput
    InputValidate -- "TXN_003 상대계좌 없음" --> NotFoundError["계좌번호 확인 안내"] --> TransferInput
    InputValidate -- "TXN_004 거래할 수 없는 계좌" --> CounterpartyError
    InputValidate -- "API-027 예금주 이름 확인" --> TransferConfirm["이체 확인 화면 - 이름님에게 N원, 계좌번호·메모 확인"]

    TransferConfirm --> SubmitTransfer["API-008 이체 요청, Idempotency-Key 자동생성"]
    SubmitTransfer --> TransferResult{"처리 결과"}
    TransferResult -- "TXN_001 출금 가능 금액 부족" --> InsufficientError["출금 가능 금액 안내"] --> TransferInput
    TransferResult -- "TXN_004 상대계좌 상태 이상" --> CounterpartyError["상대계좌 이용불가 안내"] --> TransferInput
    TransferResult -- "201 COMPLETED, 임계금액 이하" --> TransferComplete["이체 완료 화면"]
    TransferResult -- "202 PENDING_OTP, 임계금액 초과" --> OtpScreen["OTP 입력 화면 - 인증번호 입력(데모 설정을 켜면 번호를 화면에 표시), 이체 금액이 지급정지로 잡힘"]

    OtpScreen --> SubmitOtp["API-016 OTP 검증 요청"]
    SubmitOtp --> OtpResult{"검증 결과"}
    OtpResult -- "AUTH_004 불일치" --> OtpMismatch["OTP 불일치 안내, 재입력"] --> OtpScreen
    OtpResult -- "ACC_009·TXN_004 그사이 계좌 정지" --> OtpBlocked["이체 취소 안내, 번호 입력 종료"]
    OtpResult -- "AUTH_005 만료" --> OtpExpired["OTP 만료 안내, 지급정지 해제됨, 이체 재시작 유도"] --> TransferInput
    OtpResult -- "TXN_005, 또는 응답이 끊긴 뒤 만료" --> AlreadyProcessed["이미 보내졌거나 취소됐다는 안내, 재송금 버튼 없음"] --> History["출금 계좌의 거래내역"]
    OtpResult -- 성공 --> TransferComplete

    TransferComplete --> AccountDetail
```

프론트엔드에서는 API-008 응답의 HTTP 상태코드로 분기해야 한다. 201이면 이체 확인 화면에서 바로 이체 완료 화면으로 넘어가고, 202면 응답에 담긴 `transactionId`를 들고 OTP 화면으로 이동해야 한다.

`TXN_002`, `TXN_003`은 이체 확인 화면까지 가기 전, 입력 화면 단계의 클라이언트 사이드 검증이나 서버 사전 검증으로 걸러지는 것이 이상적이지만, 서버가 최종적으로 다시 검증하므로 이체 확인 화면에서도 이 에러가 돌아올 수 있다. 두 지점 모두에 에러 핸들링을 넣어야 한다.

계좌번호를 다 넣으면 API-027로 예금주를 조회하고, 이름이 확인되기 전에는 다음으로 갈 수 없다. 번호를 고쳐 넣는 동안 늦게 온 이전 응답이 새 번호의 이름을 덮지 않도록 조회 결과를 계좌번호별로 보관한다. 실패한 조회는 횟수 제한을 쓰므로 자동으로 다시 시도하지 않는다.

응답이 끊기면 실패로 단정하지 않고 "처리 결과를 확인하지 못했다"고 안내한다. 같은 내용으로 다시 누르면 뒤로 갔다 왔더라도 같은 `Idempotency-Key`를 써 두 번 나가지 않는다. 이어 간 이체가 그사이 취소됐으면(`CANCELLED`) 보냈다고 하지 않고 취소를 알린다. 응답이 오기 전에 취소나 뒤로가기(브라우저 포함)로 떠난 경우도 같다. 메모도 이체를 가르는 내용이라 보내는 중과 결과를 모르는 동안에는 고칠 수 없다. 늦게 온 응답은 새로 입력한 내용이나 화면을 바꾸지 않는다. 새로고침하면 키를 잊으므로 거래내역에서 확인해야 한다.

인증번호 확인의 응답이 끊기면 이미 보내졌을 수 있다. 다시 확인해 `TXN_005`나 `AUTH_005`가 와도, 시간이 다 돼도 "돈이 빠져나가지 않았다"고 하지 않고 거래내역으로 보낸다. `TXN_005`는 완료와 취소를 구분하지 않는다. 화면을 나갔다 오거나 같은 이체를 이어 가도 마찬가지다. 가져오기의 인증이 만료되면 가져오기 화면으로 돌아간다.

송금 입력은 계좌번호만 받는다. 휴대폰번호 송금은 번호로 계좌를 찾는 API가 없어, 고정 연락처로 완료 화면만 보여주던 흐름을 없앴다.

실제 문자를 보내지 않으므로 서버가 `demoOtpCode`를 내려주면 OTP 화면에 "데모용 인증번호"와 실제 문자가 아니라는 안내를 함께 보여준다. 값이 없으면 아무것도 보여주지 않고, 번호를 입력칸에 대신 채우지도 않는다.

202 응답을 받은 시점에 이체 금액이 출금계좌의 지급정지 금액으로 잡힌다는 점을 화면에도 반영해야 한다. OTP 화면에 머무는 동안 사용자가 다른 탭에서 계좌를 조회하면 출금 가능 금액이 줄어 있는 것이 정상이므로, OTP 화면에 대기 중인 금액을 명시해두면 혼란을 줄일 수 있다. 인증이 만료되거나 취소되면 지급정지가 해제되므로, OTP 만료 안내 후 계좌 화면으로 돌아갈 때 계좌 관련 조회를 무효화해 최신 값을 다시 받아야 한다.

## 7. 상품가입 플로우

```mermaid
flowchart TD
    Home["홈 화면"] --> ProductTab["상품 탭"]
    ProductTab --> ProductList["API-018 상품목록 조회, 목록 화면"]
    ProductList --> ProductDetail["상품상세 화면 - 이율/최소가입금액/계약기간/세금/중도해지 금리표"]
    ProductDetail --> SubscribeBtn["가입하기 버튼"]
    SubscribeBtn --> SubscribeForm["가입신청 화면 - 출금계좌 선택/가입금액 입력"]
    SubscribeForm --> SubmitSubscribe["API-012 상품가입 요청"]
    SubmitSubscribe --> SubscribeResult{"처리 결과"}
    SubscribeResult -- "PRD_001 최소금액 미달" --> MinAmountError["최소가입금액 안내"] --> SubscribeForm
    SubscribeResult -- "PRD_002 판매중지 상품" --> UnavailableError["판매중지 안내"] --> ProductList
    SubscribeResult -- 성공 --> SubscribeComplete["가입완료 화면 - 계약번호/만기일 안내"]
    SubscribeComplete --> MyContracts["API-019 내 가입상품 조회 화면"]
    SubscribeResult -- "응답이 끊김" --> Unknown["결과를 모른다는 안내, 다시 눌러도 두 번 가입되지 않음"] -- "같은 키" --> SubmitSubscribe
    MyContracts --> Home
```

### 7.1 중도해지

```mermaid
flowchart TD
    MyContracts["내 가입상품"] --> Contract["계약 화면 - 금리, 만기에 받을 세후 금액"]
    Contract --> Quote["API-046 해지 예상 - 지금 받을 금액과 만기까지 둘 때의 금액을 나란히"]
    Quote --> Confirm["한 번 더 확인"] --> Terminate["API-047 중도해지"]
    Terminate --> Result{"처리 결과"}
    Result -- "PRD_006 금액이 바뀜" --> Quote
    Result -- "응답이 끊김" --> Retry["결과를 모른다는 안내"] -- "같은 키" --> Terminate
    Result -- "PRD_003 · PRD_004 이미 끝났거나 만기일" --> Contract
    Result -- 성공 --> Done["받은 금액 - 세전 이자, 세금, 총액"]
```

지급을 보류한 계약은 받을 금액과 해지 버튼 대신 고객센터 문의를 안내한다. 가입 계좌가 해지된 계약은 만기일부터 다른 내 계좌로 받을 수 있다고 안내한다.

### 7.2 받지 못한 돈 받기

```mermaid
flowchart TD
    MyContracts["내 가입상품"] --> Notice["API-049 받지 못한 돈이 있으면 맨 위에 알림"]
    Notice --> Choose["받을 내 계좌 선택"] --> Receive["API-048 받기"]
    Receive --> Result{"처리 결과"}
    Result -- "응답이 끊김" --> Retry["결과를 모른다는 안내"] -- "같은 키" --> Receive
    Result -- 성공 --> Done["받은 금액. 원금만 받았으면 원금만 지급이라고 보여줌"]
```

## 8. 계좌해지 플로우

```mermaid
flowchart TD
    AccountDetail["계좌상세 화면"] --> CloseBtn["계좌해지 버튼"]
    CloseBtn --> CloseConfirm["해지 확인 다이얼로그"]
    CloseConfirm --> SubmitClose["API-005 계좌해지 요청"]
    SubmitClose --> CloseResult{"처리 결과"}
    CloseResult -- "ACC_008 잔액이 0원 아님" --> BalanceError["잔액을 0원으로 만든 후 재시도 안내"] --> AccountDetail
    CloseResult -- "ACC_010 지급정지 금액 잔존" --> HoldError["인증 대기 중인 이체가 있다는 안내, 완료 또는 취소 후 재시도 유도"] --> AccountDetail
    CloseResult -- "ACC_012 처리 중인 입금" --> PendingCreditError["처리 중인 입금이 있다는 안내, 잠시 후 재시도 유도"] --> AccountDetail
    CloseResult -- "ACC_013 가입 중인 상품" --> ActiveContractError["가입 중인 상품이 있다는 안내와 내 가입상품으로 가는 버튼"] --> MyContracts["내 가입상품 - 중도해지 또는 만기 확인"]
    CloseResult -- "ACC_014 진행 중인 예약" --> ScheduleError["먼저 취소하라는 안내와 예약 목록으로 가는 링크"] --> ScheduleList["예약·자동이체 목록"]
    CloseResult -- 성공 --> CloseComplete["해지완료 화면"]
    CloseComplete --> Home["홈 화면 - 계좌목록에서 제외"]
```

잔액이 0원이어도 지급정지 금액이 남아 있으면 2차 인증 대기 중인 이체가 존재한다는 뜻이므로 해지가 거절된다. 두 에러를 같은 문구로 처리하면 사용자가 무엇을 해야 하는지 알 수 없으니 분리해서 안내한다.

## 8.1 예약·자동이체 플로우

```mermaid
flowchart TD
    Menu["전체 탭"] --> List["예약·자동이체 목록 - 다음 실행일, 지난 결과와 실패 이유"]
    List --> From["출금 계좌 선택"] --> Recipient["받는 계좌 - API-027 예금주 확인"]
    Recipient --> Amount["금액"] --> When["한 번 / 매달, 날짜와 종료일"]
    When --> Confirm["확인 - 받는 사람, 첫 실행일, 꺼진 날은 다음 운영일에 실행 안내"]
    Confirm --> Submit["API-029 등록"]
    Submit -- "ACTIVE" --> Done["등록 완료 - 첫 실행일"]
    Submit -- "PENDING_OTP, 1천만 원 초과" --> Otp["인증번호 입력"]
    Submit -- "SCH_001 20건" --> Limit["하나를 취소하라는 안내"]
    Otp -- "성공" --> Done
    Otp -- "AUTH_004" --> Otp
    Otp -- "AUTH_005" --> Again["등록되지 않았다는 안내"] --> Confirm
    Otp -- "TXN_005, 또는 응답이 끊긴 뒤 AUTH_005" --> Check{"API-031 상태 조회"}
    Check -- "ACTIVE·COMPLETED" --> Done
    Check -- "CANCELLED" --> Again
    Check -- "모름" --> List
    List --> Detail["상세 - 회차별 예정일과 실제 실행 시각"]
    Detail --> Cancel["한 번 더 묻고 API-032 취소"] --> Detail
```

인증을 마치지 않은 예약은 목록에서도 "아직 등록되지 않았다"고 보여준다. 다시 등록할 때는 새 `Idempotency-Key`를 쓴다. 같은 키를 쓰면 이미 취소된 처음 예약이 돌아온다. 응답이 끊긴 등록은 같은 키로 이어 가고, 취소된 예약이 돌아오면 등록됐다고 하지 않는다. 이어 간 등록은 인증 시간이 다 돼도 등록되지 않았다고 하지 않고 상태를 조회하거나 예약 목록으로 보낸다.

### 8.2 어드민

같은 앱의 `/admin` 아래에 있다. 고객 화면과 쿠키, 요청 도구, 조회 캐시를 나눠 한 브라우저에서 둘 다 써도 서로 영향이 없다. 너비가 1024px 이상이면 고객 화면의 오른쪽 여백에 어드민을 새 탭으로 여는 안내가 보인다.

```mermaid
flowchart TD
    Login["/admin/login"] -- "API-023" --> Must{"임시 비밀번호?"}
    Login -- "체험, API-033" --> Summary
    Must -- "예, AUTH_007" --> Password["비밀번호 바꾸기 - 다른 메뉴 없음"] --> Login
    Must -- "아니오" --> Summary["요약 - 미확인 이상거래, 승인 대기, 정지 계좌"]
    Summary --> Customers["고객·계좌 - 검색"] --> Customer["고객 상세"] --> Account["계좌 상세 - 거래내역"]
    Account -- "사유, API-004" --> Suspended["정지·휴면"]
    Suspended -- "사유, API-040 요청" --> Waiting["승인 대기 - 요청한 사람에게는 취소만"]
    Summary --> Releases["해제 승인"]
    Waiting --> Releases
    Releases -- "다른 운영자 승인" --> Active["정상"]
    Releases -- "반려, 사유" --> Suspended
    Summary --> Suspicious["이상거래"] -- "맡기" --> Investigating["확인 중"]
    Investigating -- "메모와 결론" --> Concluded["정상 / 의심 확정 - 바꿀 수 없음"]
    Concluded --> Account
    Summary --> Audit["감사로그 - 기간·한 일·사람·대상·요청 번호"]
    Summary --> Operators["운영자 - 관리자만"]
    Summary --> Ctr["고액현금거래 - 거래일로 찾기"] --> Account
    Summary -- "실패한 배치나 장부 불일치 경고" --> Batch["배치 현황 - 잡, 실행 이력, 대사 결과"]
    Batch --> Mismatch["원장 대사 상세 - 어긋난 계좌"] --> Account
    Summary -- "마감이 막히거나 밀림 경고" --> Closing["일마감 - 기초잔액과 날짜별 상태"]
    Closing --> ClosingDetail["일계표 - 계정별 금액, 막힌 이유와 어긋난 거래, 늦은 거래"]
    ClosingDetail -- "계정 선택" --> Entries["계정 내역 - 그 마감에 들어간 기록"]
    Audit -- "요청 번호, 앞뒤 5분" --> Logs["서버 로그 - 체험은 볼 수 없음"]
```

- 역할에 없는 메뉴와 버튼은 보이지 않는다. 실제 판정은 서버가 한다.
- 409를 받으면 이유를 보이고 목록을 다시 받는다. 응답이 끊기면 성공이라고 하지 않고 다시 조회한다.
- 일마감은 조회만 한다. 막힌 날의 금액은 확정한 값이 아니라고 알리고 내역은 비워 둔다. 고치는 절차는 `runbook/accounting.md`에 있다.
- 서버 로그는 결과가 없을 때와 로그 저장소를 쓸 수 없을 때를 다르게 알린다. 로그 내용은 글자로만 그린다.
- 세션이 끝나면 로그인한 뒤 보던 화면으로 돌아온다. 돌아갈 주소는 `/admin/`으로 시작하는 것만 받아 외부 사이트로 보내지 못하게 한다.
- 고객의 인증번호 화면은 ACC_009와 TXN_004를 받으면 이체가 취소됐다고 알리고 입력을 끝낸다. 받는 계좌가 정지됐다는 사실은 알리지 않고 "지금 보낼 수 없다"고만 한다.

## 9. 프론트엔드 구현 시 참고사항

공통 에러 처리는 화면마다 개별로 짜기보다, API설계.md 2.7절의 공통 에러코드(`COMMON_001`~`COMMON_011`)는 전역 인터셉터에서 한 번에 처리하고, 도메인 에러코드(`ACC_`, `TXN_`, `AUTH_`, `PRD_` 접두어)만 각 화면에서 개별 처리하는 구조를 권장한다. 이렇게 나누면 이 문서의 각 플로우에 그려진 도메인 에러 분기만 화면별로 구현하면 되고, 인증 만료나 서버 오류, 위조 방지 토큰 불일치 같은 공통 케이스는 신경 쓸 필요가 없어진다.

화면 전환은 이 문서에 그려진 순서를 그대로 라우터의 페이지 스택으로 옮기면 된다. 예를 들어 이체 플로우는 이체입력 → 이체확인 → (OTP입력) → 이체완료 순으로 뒤로가기 스택이 쌓이되, 이체완료 화면에서 뒤로가기를 누르면 이체입력이 아니라 계좌상세로 바로 돌아가도록 스택을 정리하는 처리가 필요하다. 이는 이체 완료 후 실수로 중복 이체 화면으로 돌아가는 것을 막기 위함이다.

금액을 바꾸는 요청 이후에는 계좌 관련 조회를 무효화해 최신 잔액과 출금 가능 금액을 다시 받아야 한다. 무효화 시점은 입출금과 이체의 완료 응답, 그리고 2차 인증의 대기 진입과 완료·취소 시점 전부다. 대기 진입 시점을 빠뜨리면 지급정지가 반영되지 않은 출금 가능 금액이 화면에 남는다.
