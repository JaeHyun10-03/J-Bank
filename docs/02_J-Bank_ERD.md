# J-Bank 코어시스템 ERD 설계

문서 버전: v1.3
작성일: 2026-07-21
최종 수정: 2026-07-29
DB: PostgreSQL 기준

## 버전 이력

| 버전 | 일자 | 변경 내용 |
|---|---|---|
| v1.0 | 2026-07-21 | 최초 작성 |
| v1.1 | 2026-07-21 | CustomerRiskAssessmentHistory, CtrReportQueue 엔티티 추가 |
| v1.2 | 2026-07-26 | Account에 지급정지 금액 컬럼 추가, Transaction 상태 기계 정의, 관련 인덱스 반영 |
| v1.3 | 2026-07-29 | kyc_grade 값 체계를 GENERAL/CDD/EDD 3단계로 명시(API설계 문서 API-001 응답 예시와 통일, 기존 "CDD 또는 EDD" 표기 오류 수정) |
| v1.4 | 2026-12-24 | Operator 추가, 거래 유형에 INTEREST·MATURITY_PRINCIPAL 명시, 가입 중 계약의 계좌 부분 인덱스 추가, assessed_by 값 정정 |
| v1.5 | 2026-12-24 | ScheduledTransfer·ScheduledTransferRun 추가(V22), 원장의 거래 뒤 잔액 조회 인덱스 추가(V21) |
| v1.6 | 2027-01-01 | Operator에 역할·비밀번호 변경 필요 추가(V25·V29), AuditLog에 요청 번호 추가(V23), AccountReleaseRequest·SuspiciousTransaction 추가(V27·V28), 운영자 목록용 인덱스 반영(V24·V26) |
| v1.7 | 2027-01-01 | ReconciliationRun·ReconciliationMismatch 추가(V30), 고액현금거래의 거래일 인덱스를 실제로 생성(V31) |
| v1.8 | 2027-01-02 | GlEntry·DailyClosing 추가(V32), ReconciliationRun에 은행 쪽 검사 추가(V33), 거래 유형에 SUBSCRIPTION 추가 |
| v1.9 | 2027-01-02 | ProductContract에 가입 조건과 멱등키 추가(V34·V35), ContractPayout과 예수금 계정 추가(V36), 거래 유형에 TERMINATED_PRINCIPAL·UNPAID_PRINCIPAL 추가 |

## 1. ERD 다이어그램

```mermaid
erDiagram
    CUSTOMER ||--o{ ACCOUNT : "보유"
    CUSTOMER ||--o{ PRODUCT_CONTRACT : "가입"
    CUSTOMER ||--o{ CUSTOMER_RISK_ASSESSMENT_HISTORY : "이력"
    CUSTOMER ||--o{ CTR_REPORT_QUEUE : "대상"
    ACCOUNT ||--o{ LEDGER_ENTRY : "원장 기록"
    ACCOUNT ||--o{ PRODUCT_CONTRACT : "연계"
    ACCOUNT ||--o{ CTR_REPORT_QUEUE : "관련"
    TRANSACTION ||--o{ LEDGER_ENTRY : "생성"
    PRODUCT ||--o{ PRODUCT_CONTRACT : "정의"

    CUSTOMER {
        customer_id bigint PK
        name varchar
        resident_reg_no_encrypted varchar
        resident_reg_no_hash varchar UK
        birth_date date
        phone_encrypted varchar
        address_encrypted varchar
        occupation varchar
        identity_verification_method varchar
        identity_verified_at timestamptz
        kyc_grade varchar
        aml_risk_level varchar
        transaction_purpose varchar
        fund_source varchar
        status varchar
        created_at timestamptz
        updated_at timestamptz
    }

    ACCOUNT {
        account_id bigint PK
        account_number varchar UK
        customer_id bigint FK
        account_type varchar
        status varchar
        current_balance_cache numeric
        hold_amount numeric
        opened_at timestamptz
        closed_at timestamptz
        created_at timestamptz
        updated_at timestamptz
    }

    LEDGER_ENTRY {
        entry_id bigint PK
        account_id bigint FK
        transaction_id bigint FK
        entry_type varchar
        amount numeric
        balance_after_snapshot numeric
        occurred_at timestamptz
        created_at timestamptz
    }

    TRANSACTION {
        transaction_id bigint PK
        transaction_type varchar
        from_account_id bigint FK
        to_account_id bigint FK
        amount numeric
        idempotency_key varchar UK
        status varchar
        memo varchar
        processed_at timestamptz
        created_at timestamptz
    }

    PRODUCT {
        product_code varchar PK
        product_name varchar
        interest_rate numeric
        min_subscription_amount numeric
        contract_period_months int
        created_at timestamptz
    }

    PRODUCT_CONTRACT {
        contract_id bigint PK
        customer_id bigint FK
        product_code varchar FK
        account_id bigint FK
        subscription_amount numeric
        subscribed_at date
        maturity_at date
        status varchar
        interest_rate numeric
        contract_period_months int
        early_termination_rule varchar
        idempotency_key varchar UK
        created_at timestamptz
    }

    CUSTOMER_RISK_ASSESSMENT_HISTORY {
        assessment_id bigint PK
        customer_id bigint FK
        kyc_grade varchar
        aml_risk_level varchar
        transaction_purpose varchar
        fund_source varchar
        assessed_by varchar
        assessed_at timestamptz
    }

    CTR_REPORT_QUEUE {
        report_id bigint PK
        customer_id bigint FK
        account_id bigint FK
        transaction_date date
        total_cash_amount numeric
        status varchar
        created_at timestamptz
    }

    OPERATOR {
        operator_id bigint PK
        login_id varchar
        password_hash varchar
        status varchar
        token_version bigint
        created_at timestamptz
    }

    AUDIT_LOG {
        log_id bigint PK
        event_type varchar
        actor_type varchar
        actor_id varchar
        target_type varchar
        target_id varchar
        detail jsonb
        occurred_at timestamptz
    }

```

AuditLog는 target_type과 target_id로 임의 엔티티를 참조하는 범용 로그 테이블이라 강한 외래키를 걸지 않고, 애플리케이션 레벨에서만 관계를 관리한다.

## 2. 엔티티별 상세 스키마

### 2.1 Customer

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| customer_id | BIGSERIAL | PK | 내부 대리키 |
| name | VARCHAR(100) | NOT NULL | 고객명 |
| resident_reg_no_encrypted | VARCHAR(255) | NOT NULL | 실명번호, 컬럼 레벨 암호화 저장 |
| resident_reg_no_hash | VARCHAR(64) | NOT NULL, UNIQUE | 실명번호 해시값, 중복 CIF 생성 방지용 조회 키 |
| birth_date | DATE | NOT NULL | 생년월일 |
| phone_encrypted | VARCHAR(255) | NOT NULL | 연락처, 암호화 저장 |
| address_encrypted | VARCHAR(500) | NULL | 주소, 암호화 저장 |
| occupation | VARCHAR(100) | NULL | 직업정보 |
| identity_verification_method | VARCHAR(20) | NOT NULL | FACE_TO_FACE 또는 NON_FACE_TO_FACE |
| identity_verified_at | TIMESTAMPTZ | NOT NULL | 실명확인 완료 시각 |
| kyc_grade | VARCHAR(20) | NOT NULL | GENERAL, CDD, EDD 중 하나. aml_risk_level LOW→GENERAL, MEDIUM→CDD, HIGH→EDD |
| aml_risk_level | VARCHAR(10) | NOT NULL | LOW, MEDIUM, HIGH |
| transaction_purpose | VARCHAR(200) | NULL | EDD 대상만 필수 |
| fund_source | VARCHAR(200) | NULL | EDD 대상만 필수 |
| status | VARCHAR(20) | NOT NULL, DEFAULT 'ACTIVE' | ACTIVE, DORMANT, CLOSED |
| created_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |
| updated_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |

실명번호를 암호화 컬럼과 해시 컬럼으로 나눈 이유는, 신규 고객 등록 시 기존 CIF 중복 여부를 확인하려면 매번 복호화 후 비교하는 것보다 결정론적 해시(HMAC-SHA256 등)로 색인해 조회하는 편이 안전하고 빠르기 때문이다. 원문 복호화는 실명확인이나 감사 조회처럼 꼭 필요한 경우에만 수행한다.

### 2.2 Account

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| account_id | BIGSERIAL | PK | 내부 대리키 |
| account_number | VARCHAR(20) | NOT NULL, UNIQUE | 대외 계좌번호, 은행 자체 채번 규칙(지점코드-일련번호-체크디지트) |
| customer_id | BIGINT | NOT NULL, FK → customer.customer_id | 소유 고객 |
| account_type | VARCHAR(20) | NOT NULL | CHECKING(보통예금) 등 |
| status | VARCHAR(20) | NOT NULL, DEFAULT 'ACTIVE' | ACTIVE, SUSPENDED, DORMANT, CLOSED |
| current_balance_cache | NUMERIC(19,2) | NOT NULL, DEFAULT 0 | 조회 성능용 잔액 캐시, 원장 합산 결과와 주기적으로 대사 |
| hold_amount | NUMERIC(19,2) | NOT NULL, DEFAULT 0, CHECK (hold_amount >= 0 AND hold_amount <= current_balance_cache) | 지급정지 금액. 2차 인증 대기 중인 이체 금액의 합 |
| opened_at | TIMESTAMPTZ | NOT NULL | 개설일시 |
| closed_at | TIMESTAMPTZ | NULL | 해지일시 |
| created_at / updated_at | TIMESTAMPTZ | NOT NULL | |

current_balance_cache를 둔 이유를 짚어드릴게요. FR-TXN-004는 잔액을 원장 엔트리 합산으로 계산하도록 정의되어 있는데, 이는 데이터 정합성의 근거를 원장에 두겠다는 설계 의도이지 매 조회마다 전체 원장을 스캔하라는 뜻은 아닙니다. 실무에서는 원장을 신뢰 가능한 단일 진실 공급원으로 유지하되, 조회 성능을 위해 계좌 테이블에 캐시 컬럼을 두고 트랜잭션 처리 시 함께 갱신하는 방식을 씁니다. 두 값이 어긋나면 FR-TXN-006 정합성 검증 배치가 잡아내는 구조입니다.

**hold_amount와 출금 가능 금액**

hold_amount는 v1.2에서 추가한 컬럼이다. FR-AUTH-003의 고액이체 2차 인증에서 나오는 문제를 해결하기 위한 것이다.

임계금액을 초과하는 이체는 즉시 완료되지 않고 인증 대기 상태로 남는다. 이때 대기 중인 금액을 잔액에서 차감하지 않으면 같은 잔액으로 여러 건의 대기 거래를 만들 수 있어서, 인증을 순서대로 통과시키면 잔액을 초과한 출금이 발생한다. 반대로 잔액을 실제로 차감해버리면 원장에 아직 기록되지 않은 금액이 잔액에서 사라진 상태가 되어 원장 합산과 캐시 잔액이 어긋난다.

실무에서 쓰는 해법은 잔액과 출금 가능 금액을 분리하는 것이다. 잔액은 원장에 기록된 실제 금액이고, 출금 가능 금액은 여기서 지급정지된 금액을 뺀 값이다.

```
출금 가능 금액 = current_balance_cache - hold_amount
```

출금과 이체는 잔액이 아니라 출금 가능 금액을 기준으로 검증한다. 이체가 인증 대기 상태로 들어가면 그 금액이 hold_amount에 더해지고, 인증이 완료되면 hold_amount에서 빼면서 원장에 차변 엔트리를 기록한다. 인증이 실패하거나 유효시간이 지나면 원장에 아무것도 기록하지 않고 hold_amount만 되돌린다.

이 구조의 이점은 원장이 오염되지 않는다는 것이다. 지급정지는 계좌 상태의 일부이고 원장은 확정된 금전 이동만 담는다. 인증 대기 중인 거래가 취소되어도 원장에는 흔적이 남지 않으므로, 정합성 대사가 실패하는 일이 없다.

출금 가능 금액을 별도 컬럼으로 두지 않고 파생 계산하는 이유는, 컬럼을 하나 더 두면 세 값이 서로 어긋날 수 있는 조합이 늘어나기 때문이다. 두 값만 저장하고 세 번째는 항상 계산한다.

CHECK 제약으로 hold_amount가 음수가 되거나 잔액을 초과하는 것을 막는다. 두 조건 모두 애플리케이션 로직에서 이미 보장하지만, 지급정지 해제 로직에 결함이 생겼을 때 조용히 데이터가 오염되는 대신 즉시 실패하게 만드는 편이 낫다.

이 컬럼이 실제로 쓰이는 시점은 W5의 고액이체 2차 인증이지만, 스키마에는 W1부터 포함한다. 잔액을 다루는 컬럼을 나중에 추가하면 이미 쌓인 계좌 데이터에 대한 보정 마이그레이션이 필요해진다.

### 2.3 LedgerEntry

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| entry_id | BIGSERIAL | PK | |
| account_id | BIGINT | NOT NULL, FK → account.account_id | |
| transaction_id | BIGINT | NOT NULL, FK → transaction.transaction_id | |
| entry_type | VARCHAR(10) | NOT NULL | DEBIT 또는 CREDIT |
| amount | NUMERIC(19,2) | NOT NULL, CHECK (amount > 0) | |
| balance_after_snapshot | NUMERIC(19,2) | NOT NULL | 해당 엔트리 반영 직후 잔액 스냅샷 |
| occurred_at | TIMESTAMPTZ | NOT NULL | |
| created_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |

이 테이블은 append-only로만 사용하고 UPDATE, DELETE는 애플리케이션 레벨에서 금지한다. 리포지토리에서 해당 메서드를 노출하지 않고, JPA 엔티티 리스너에서 `@PreUpdate`와 `@PreRemove` 시 예외를 던지는 이중 방어를 둔다. 데이터량이 커질 것을 감안해 Phase 3에서는 occurred_at 기준 월별 파티셔닝을 고려한다.

balance_after_snapshot은 지급정지를 반영하지 않은 잔액이다. 원장은 확정된 금전 이동만 담으므로 스냅샷도 잔액 기준이며, 출금 가능 금액은 계좌 테이블에서만 계산한다.

### 2.4 Transaction

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| transaction_id | BIGSERIAL | PK | |
| transaction_type | VARCHAR(20) | NOT NULL | DEPOSIT, WITHDRAWAL, TRANSFER, INTEREST(만기 이자), MATURITY_PRINCIPAL(만기 원금), SUBSCRIPTION(상품 가입), TERMINATED_PRINCIPAL(중도해지 원금), UNPAID_PRINCIPAL(뒤늦게 준 만기 원금). v1.8 전의 가입은 WITHDRAWAL로 남아 있고 `is_subscription` 함수로 알아본다 |
| from_account_id | BIGINT | NULL, FK → account.account_id | 출금 계좌, 입금 단독 거래 시 NULL |
| to_account_id | BIGINT | NULL, FK → account.account_id | 입금 계좌, 출금 단독 거래 시 NULL |
| amount | NUMERIC(19,2) | NOT NULL, CHECK (amount > 0) | |
| idempotency_key | VARCHAR(64) | NOT NULL, UNIQUE | 고객 요청은 UUID만 받는다. 서버가 만드는 거래는 `SUBSCRIBE-`·`PRINCIPAL-`·`INTEREST-` 접두어(상품)나 임의 UUID(예약이체)를 쓴다. 형식을 제한하지 않으면 고객이 시스템 키를 먼저 써 돈이 빠지지 않는 가입을 만들 수 있다 |
| status | VARCHAR(20) | NOT NULL | 아래 상태 기계 참조 |
| memo | VARCHAR(200) | NULL | |
| processed_at | TIMESTAMPTZ | NULL | |
| created_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |

idempotency_key에 유니크 제약을 걸어두면, 동시에 같은 키로 두 요청이 들어와도 DB가 두 번째 삽입을 유니크 제약 위반으로 막아준다. 애플리케이션 로직의 중복 확인과 DB 제약을 이중으로 두는 편이 안전하다.

**거래 상태 기계**

v1.0은 status를 PENDING, COMPLETED, FAILED 세 가지로 정의했는데, 2차 인증 대기와 대기 만료를 표현할 수 없었다. API설계 문서가 이미 `PENDING_OTP`를 사용하고 있어 두 문서가 어긋난 상태였다. v1.2에서 다섯 가지로 확장하고 허용 전이를 명시한다.

| 상태 | 의미 |
|---|---|
| PENDING | 처리 시작, 원장 기록 전 |
| PENDING_OTP | 임계금액 초과로 2차 인증 대기, 지급정지 설정됨 |
| COMPLETED | 원장 기록 완료 |
| FAILED | 검증 실패 또는 처리 중 오류 |
| CANCELLED | 인증 실패 한도 초과 또는 유효시간 경과로 취소, 지급정지 해제됨 |

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> COMPLETED : 임계금액 이하, 원장 기록 성공
    PENDING --> PENDING_OTP : 임계금액 초과
    PENDING --> FAILED : 검증 실패
    PENDING_OTP --> COMPLETED : 인증 성공, 지급정지 확정
    PENDING_OTP --> CANCELLED : 인증 실패 한도 초과 또는 만료
    COMPLETED --> [*]
    FAILED --> [*]
    CANCELLED --> [*]
```

COMPLETED, FAILED, CANCELLED는 종료 상태이며 어떤 전이도 허용하지 않는다. 이 규칙은 애플리케이션 레벨에서 명시적인 상태 기계로 구현하고, 허용되지 않은 전이 시도에는 예외를 던진다. 금융 거래에서 종료된 거래의 상태가 다시 바뀌는 것은 어떤 경로로도 허용되지 않아야 한다.

### 2.5 Product / ProductContract

Product: product_code(PK), product_name, interest_rate NUMERIC(5,4), min_subscription_amount NUMERIC(19,2), contract_period_months INT.

ProductContract: contract_id(PK), customer_id(FK), product_code(FK), account_id(FK), subscription_amount, subscribed_at, maturity_at, status(ACTIVE/MATURED/TERMINATED), interest_rate, contract_period_months, early_termination_rule, idempotency_key(UNIQUE).

금리·개월 수·중도해지 규칙의 버전은 가입할 때의 값이다(V34, ADR 0022). 셋은 함께 있거나 함께 비어 있다. 비어 있으면 적용 전에 끝났거나 이전 버전이 넣은 계약이다.

ContractPayout(`contract_payouts`): 계약의 돈을 돌려준 기록이다. contract_id가 UNIQUE라 한 계약은 한 번만 지급한다. 지급 종류(MATURITY/EARLY_TERMINATION/UNPAID), 원금, 적용 금리, 맡긴 날수, 세전 이자, 소득세, 지방소득세, 받은 계좌, 시각, 원금과 이자의 거래번호, 멱등키(UNIQUE, 배치는 NULL)를 담는다. 이자를 예전에 지급하고 원금만 준 계약은 이자에 관한 값이 모두 NULL이고, 0은 이자가 0원이라는 뜻이다.

정기예금처럼 계좌 자체가 곧 상품 계약인 경우와, 자유적립식 적금처럼 별도 입출금 계좌에서 자동이체로 적립하는 경우가 모두 있어서, account_id를 통해 계약과 계좌를 느슨하게 연결하는 구조로 뒀다.

### 2.6 CustomerRiskAssessmentHistory

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| assessment_id | BIGSERIAL | PK | |
| customer_id | BIGINT | NOT NULL, FK → customer.customer_id | |
| kyc_grade | VARCHAR(20) | NOT NULL | |
| aml_risk_level | VARCHAR(10) | NOT NULL | |
| transaction_purpose | VARCHAR(200) | NULL | |
| fund_source | VARCHAR(200) | NULL | |
| assessed_by | VARCHAR(50) | NOT NULL | SYSTEM(가입 때 자동 판정) 또는 CUSTOMER(본인이 EDD 제출) |
| assessed_at | TIMESTAMPTZ | NOT NULL | |

Customer 테이블은 현재 시점의 KYC등급과 AML위험도만 들고 있는데, 감독당국 검사 시에는 특정 시점에 왜 그 등급으로 판단했는지 근거를 제출해야 한다. 그래서 등급이 바뀔 때마다 이 이력 테이블에 스냅샷을 남긴다.

### 2.7 CtrReportQueue

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| report_id | BIGSERIAL | PK | |
| customer_id | BIGINT | NOT NULL, FK → customer.customer_id | |
| account_id | BIGINT | NOT NULL, FK → account.account_id | |
| transaction_date | DATE | NOT NULL | |
| total_cash_amount | NUMERIC(19,2) | NOT NULL | |
| status | VARCHAR(20) | NOT NULL | PENDING, LOGGED |
| created_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |

FR-SUP-004의 판별 결과를 적재하는 큐 테이블. 실제 전송 대신 로그 출력으로 대체하기로 한 부분이라 status는 PENDING과 LOGGED 두 가지만 쓴다.

### 2.8 AuditLog

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| log_id | BIGSERIAL | PK | |
| event_type | VARCHAR(50) | NOT NULL | 예: ACCOUNT_STATUS_CHANGED, TRANSFER_COMPLETED |
| actor_type | VARCHAR(20) | NOT NULL | CUSTOMER, SYSTEM, OPERATOR |
| actor_id | VARCHAR(50) | NULL | SYSTEM이면 비어 있다 |
| target_type | VARCHAR(50) | NOT NULL | ACCOUNT, CUSTOMER, TRANSACTION, OPERATOR, SUSPICIOUS_TRANSACTION, LIST(목록 열람) |
| target_id | VARCHAR(50) | NOT NULL | |
| detail | JSONB | NULL | 변경 전/후 값 등 구조화된 상세 |
| occurred_at | TIMESTAMPTZ | NOT NULL | |
| request_id | VARCHAR(36) | NULL | 응답의 `X-Request-Id`, 서버 로그의 `traceId`와 같은 값. 배치와 워커의 기록은 비어 있다 |

비밀번호, 인증번호, 토큰, 검색어, 고객의 이름·전화번호·주소는 `detail`에 넣지 않는다.

### 2.9 Operator

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| operator_id | BIGSERIAL | PK | |
| login_id | VARCHAR(50) | NOT NULL, UNIQUE | |
| password_hash | VARCHAR(255) | NOT NULL | bcrypt |
| role | VARCHAR(20) | NOT NULL, DEFAULT 'VIEWER', CHECK | VIEWER(조회), PROCESSOR(처리), ADMIN(관리자), DEMO(체험). 기본값은 권한이 가장 적은 역할이다 |
| password_change_required | BOOLEAN | NOT NULL, DEFAULT FALSE | 임시 비밀번호를 본인이 바꿀 때까지 true. 그동안 다른 기능을 쓸 수 없다 |
| status | VARCHAR(20) | NOT NULL, CHECK | ACTIVE, DISABLED |
| token_version | BIGINT | NOT NULL, DEFAULT 0 | 로그아웃, 사용 중지, 비밀번호 변경·초기화 때 1 늘려 이미 발급된 토큰을 무효로 한다 |
| created_at | TIMESTAMPTZ | NOT NULL, DEFAULT now() | |

고객과 관계가 없는 별도 계정이다(ADR 0016). 감사로그의 `actor_type=OPERATOR`일 때 `actor_id`가 이 표의 operator_id다.

체험 계정은 모두가 함께 쓰는 한 행이다. 비밀번호 해시 자리에는 어떤 입력과도 맞지 않는 값을 넣어 아이디로 로그인할 수 없다(ADR 0019).

### 2.10 ScheduledTransfer / ScheduledTransferRun

`scheduled_transfers`는 등록 한 건이다. 매달 반복도 다음 회차 하나만 들고 있고, 지난 회차는 `scheduled_transfer_runs`에 남긴다.

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| scheduled_transfer_id | BIGSERIAL | PK | |
| customer_id | BIGINT | NOT NULL, FK | |
| from_account_id, to_account_id | BIGINT | NOT NULL, FK, 서로 다름 | |
| amount | NUMERIC(19,2) | NOT NULL, CHECK (amount > 0) | |
| memo | VARCHAR(200) | NULL | |
| repeat_type | VARCHAR(10) | NOT NULL, CHECK | ONCE, MONTHLY |
| day_of_month | INTEGER | MONTHLY면 필수(1~31), ONCE면 NULL | 없는 달은 말일 |
| start_date, end_date | DATE | start_date만 NOT NULL | end_date는 MONTHLY에서만 선택 |
| status | VARCHAR(20) | NOT NULL, CHECK | PENDING_OTP, ACTIVE, COMPLETED, CANCELLED |
| next_due_date | DATE | NULL | 다음 회차의 예정일 |
| next_run_at | TIMESTAMPTZ | CHECK: ACTIVE일 때만 값이 있다 | 재시도를 기다리면 재시도 시각 |
| otp_expires_at | TIMESTAMPTZ | PENDING_OTP면 필수 | |
| activated_at | TIMESTAMPTZ | NULL | 비어 있으면 인증을 마치지 않아 시작된 적이 없다 |
| idempotency_key | VARCHAR(64) | UNIQUE(customer_id, idempotency_key) | |
| created_at, updated_at | TIMESTAMPTZ | NOT NULL | |

| 컬럼(runs) | 타입 | 제약 | 설명 |
|---|---|---|---|
| run_id | BIGSERIAL | PK | |
| scheduled_transfer_id, due_date | BIGINT, DATE | UNIQUE(둘 다), FK | 같은 회차가 두 번 생기지 않는다 |
| status | VARCHAR(20) | NOT NULL, CHECK | RETRYING, SUCCEEDED, FAILED, CANCELLED |
| transaction_key | VARCHAR(64) | NOT NULL, UNIQUE | 거래 멱등키로 쓸 임의 UUID |
| transaction_id | BIGINT | UNIQUE, FK, CHECK: SUCCEEDED일 때만 값이 있다 | |
| failure_code | VARCHAR(60) | NULL | |
| first_attempted_at, last_attempted_at, created_at | TIMESTAMPTZ | NOT NULL | 재시도 기한은 첫 시도일로 판단한다 |

### 2.11 AccountReleaseRequest

정지·휴면 계좌를 정상으로 되돌리는 요청이다. 요청한 사람과 승인한 사람이 달라야 한다(ADR 0019).

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| release_request_id | BIGSERIAL | PK | |
| account_id | BIGINT | FK, NOT NULL | |
| status | VARCHAR(20) | NOT NULL, CHECK | PENDING, APPROVED, REJECTED, CANCELLED |
| reason | VARCHAR(200) | NOT NULL | 해제 사유 |
| requested_by / requested_at | BIGINT FK / TIMESTAMPTZ | NOT NULL | 요청한 운영자와 시각 |
| decided_by / decided_at | BIGINT FK / TIMESTAMPTZ | NULL | 처리한 운영자와 시각. 계좌 상태가 바뀌어 저절로 닫히면 처리한 사람이 없다 |
| decision_reason | VARCHAR(200) | NULL | 반려 사유, 저절로 닫힌 이유 |

CHECK 제약으로 승인된 행은 `decided_by`가 있고 `requested_by`와 달라야 한다. 애플리케이션에 결함이 있어도 혼자 승인한 기록은 저장되지 않는다.

### 2.12 SuspiciousTransaction

탐지 배치가 규칙에 걸린 거래를 넣고, 운영자가 처리 상태를 바꾼다. 같은 거래가 여러 규칙에 걸리면 규칙마다 한 행이다.

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| suspicious_transaction_id | BIGSERIAL | PK | |
| transaction_id, account_id | BIGINT | FK, NOT NULL | 걸린 거래와 보낸 계좌 |
| rule_type, amount, detail, detected_at | | NOT NULL | 탐지 결과. 배치만 쓴다 |
| case_status | VARCHAR(20) | NOT NULL, DEFAULT 'OPEN', CHECK | OPEN(미확인), INVESTIGATING(확인 중), CLEARED(정상), CONFIRMED(의심 확정) |
| assigned_to / assigned_at | BIGINT FK / TIMESTAMPTZ | NULL | 담당자. 미확인이면 비어 있고 그 밖에는 반드시 있다 |
| concluded_by / concluded_at | BIGINT FK / TIMESTAMPTZ | NULL | 결론을 낸 운영자 |
| conclusion_memo | VARCHAR(500) | NULL | 결론이 나면 필수 |

### 2.13 ReconciliationRun, ReconciliationMismatch

원장 대사를 실행할 때마다 한 건, 어긋난 계좌마다 한 행을 남긴다(ADR 0020).

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| run_id | BIGSERIAL | PK | |
| finished_at | TIMESTAMPTZ | NOT NULL | |
| checked_accounts, mismatched_accounts | INTEGER | NOT NULL | 확인한 계좌와 어긋난 계좌의 수. 100건이 넘어도 전체를 센다 |
| transfer_debit_total, transfer_credit_total, unapplied_credit_total | NUMERIC(25,2) | NOT NULL | 이체의 차변·대변 합과 미반영 입금 합 |
| transfer_balanced | BOOLEAN | NOT NULL | 차변 = 대변 + 미반영 입금 |
| stale_credit_count | BIGINT | NOT NULL | 1분 넘게 반영되지 않은 입금 수 |

`reconciliation_mismatches`의 기본 키는 (run_id, account_id)이고 잔액 캐시와 원장 합을 담는다. 실행마다 최대 100건이다. 저장할 때 계좌 행을 잠그지 않도록 계좌에 외래 키를 걸지 않는다.

V33이 은행 쪽 검사의 값을 더했다: 모든 계정의 차변·대변 합, 정기예금 잔액과 가입 중인 계약의 합, 마감한 보통예금 잔액과 원장 합, 다음 마감에 들어갈 늦은 기록의 수. 검사하지 않던 때의 기록은 NULL이다.

### 2.14 GlEntry

고객 원장 한 줄의 상대가 되는 은행 쪽 기록이다(ADR 0021). 같은 트랜잭션에서 같은 금액과 시각으로 남는다. 세금을 뗀 이자만 세전 금액과 세금으로 나뉜다(ADR 0022). 이체는 양쪽이 고객 원장이라 여기에 적지 않는다.

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| gl_entry_id | BIGSERIAL | PK | |
| transaction_id | BIGINT | FK, NOT NULL | 한 거래에 한 줄. 이자만 예수금 줄이 하나 더 있을 수 있다. UNIQUE(transaction_id, 예수금인지) |
| account_code | VARCHAR(30) | NOT NULL, CHECK | CASH(현금), TIME_DEPOSIT(정기예금), INTEREST_EXPENSE(이자비용), WITHHOLDING_TAX(예수금), UNPAID_PRINCIPAL(미지급 원금) |
| entry_type | VARCHAR(10) | NOT NULL, CHECK | DEBIT, CREDIT |
| amount | NUMERIC(19,2) | NOT NULL, CHECK (amount > 0) | |
| occurred_at | TIMESTAMPTZ | NOT NULL | |

| 거래 | 차변 | 대변 |
|---|---|---|
| 입금 | 현금 | 보통예금 |
| 출금 | 보통예금 | 현금 |
| 상품 가입 | 보통예금 | 정기예금 |
| 만기 원금, 중도해지 원금 | 정기예금 | 보통예금 |
| 뒤늦게 준 만기 원금 | 미지급 원금 | 보통예금 |
| 이자 | 이자비용(세전) | 보통예금(세후) + 예수금(세금) |
| 이체, 이체 반영 | 보통예금 → 이체 미결제 | 이체 미결제 → 보통예금 |

보통예금은 `ledger_entries`이고 이체 미결제는 `pending_credits`에서 계산한다. 뷰 `accounting_entries`가 세 곳을 한 모양으로 보여준다. 뷰 `current_transaction`은 마감이 본 기록인지 판단할 때 쓰는 지금의 트랜잭션 번호다.

### 2.15 DailyClosing과 딸린 표

| 테이블 | 내용 |
|---|---|
| daily_closings | 하루의 마감 한 건. 종류(OPENING 기초잔액, DAILY), 날짜, 상태(CLOSED, BLOCKED), 구간의 시작과 끝, 마감이 본 `pg_snapshot`, 막힌 이유, 어긋난 거래와 늦은 기록의 수. DAILY는 날짜마다 하나, OPENING은 전체에 하나다 |
| daily_closing_balances | 계정마다 앞 잔액·차변·대변·잔액과 그중 늦은 기록의 몫. 잔액은 그 계정이 늘어나는 쪽을 양수로 적는다 |
| daily_closing_mismatches | 막힌 날의 어긋난 거래와 이유. 최대 100건이고 전체 수는 daily_closings에 있다 |
| daily_closing_late_entries | 앞 구간의 시각으로 늦게 들어와 이 마감에 넣은 기록. 한 기록은 한 마감에만 들어간다 |

기초잔액에서 시작해 지급할 때 주는 계정은 미지급 원금(UNPAID_PRINCIPAL)이다. 기초잔액에만 있는 계정은 이월 손익(RETAINED_EARNINGS), 원인 미상 차액(SUSPENSE)이다.

## 3. 인덱스 설계

| 테이블 | 인덱스 | 목적 |
|---|---|---|
| customer | UNIQUE(resident_reg_no_hash) | CIF 중복 방지 |
| account | UNIQUE(account_number), INDEX(customer_id) | 계좌 조회, 고객별 계좌 목록 |
| ledger_entry | INDEX(account_id, occurred_at), INDEX(transaction_id) | 거래내역 조회, 잔액 계산 |
| ledger_entry | INDEX(account_id, transaction_id) | 거래내역 한 페이지의 거래 뒤 잔액 조회(V21) |
| ledger_entry, gl_entry, transaction, pending_credit | BRIN(occurred_at, processed_at, applied_at) | 일마감이 하루치만 읽는다(V32). 시각 순서로 쌓여 B-tree보다 쓰기 비용이 작다 |
| transaction | UNIQUE(idempotency_key), INDEX(from_account_id), INDEX(to_account_id) | 멱등성 보장, 계좌별 거래 조회 |
| transaction | INDEX(status, created_at) WHERE status = 'PENDING_OTP' | 만료된 대기 거래 정리 스케줄러 |
| product_contract | INDEX(customer_id), INDEX(maturity_at) | 고객별 계약 조회, 만기 배치 대상 조회 |
| product_contract | INDEX(account_id) WHERE status = 'ACTIVE' | 계좌 해지 전 가입 중인 상품 확인(V20) |
| operator | UNIQUE(login_id) | 운영자 로그인 |
| operator | UNIQUE(role) WHERE role = 'DEMO' | 체험 계정은 하나뿐이다 |
| customer | INDEX(name text_pattern_ops, customer_id) | 운영자의 이름 앞부분 검색 |
| account | INDEX(account_id) WHERE status = 'SUSPENDED' | 요약 화면의 정지 계좌 수. 잔액이 바뀔 때 갱신되지 않는다 |
| account_release_request | UNIQUE(account_id) WHERE status = 'PENDING' | 계좌당 대기 중인 요청은 하나 |
| account_release_request | INDEX(account_id, release_request_id), INDEX(status, release_request_id) | 계좌의 마지막 요청, 상태별 최신순 |
| suspicious_transaction | INDEX(detected_at, id), INDEX(case_status, detected_at, id) | 최신순 목록, 처리 상태별 목록과 미확인 건수 |
| scheduled_transfer | INDEX(next_run_at) WHERE status = 'ACTIVE' | 실행할 예약 찾기. 끝난 예약이 쌓여도 커지지 않는다 |
| scheduled_transfer | INDEX(otp_expires_at) WHERE status = 'PENDING_OTP' | 만료된 인증 대기 정리 |
| scheduled_transfer | INDEX(from_account_id) WHERE status IN ('ACTIVE', 'PENDING_OTP') | 계좌 해지 전 진행 중인 예약 확인 |
| scheduled_transfer | INDEX(customer_id, scheduled_transfer_id) | 고객의 예약 목록 |
| audit_log | INDEX(occurred_at, log_id), INDEX(actor_id, occurred_at, log_id), INDEX(target_id, occurred_at, log_id) | 기간별·행위자별·대상별 최신순 조회(V24). 시각이 같은 행이 있어 번호까지 정렬한다 |
| audit_log | INDEX(request_id) WHERE request_id IS NOT NULL | 요청 번호로 찾기(V23) |
| ctr_report_queue | INDEX(transaction_date, report_id) | 거래일의 최신순 조회(V31) |

이 표의 인덱스 가운데 두 개의 부분 인덱스만 초기부터 생성한다. 나머지 조회용 인덱스는 구현계획 7.3절에 따라 W6의 측정 후에 근거와 함께 반영한다. 부분 인덱스 두 개를 예외로 두는 이유는 둘 다 폴링이나 스케줄러가 주기적으로 반복 실행하는 조회이고, 테이블이 커질수록 비용이 나빠지는 구조여서 데이터가 적을 때 넣어두는 편이 낫기 때문이다.

## 4. 설계 노트

- 모든 PK는 대리키(BIGSERIAL)를 쓰고, 계좌번호처럼 외부에 노출되는 값은 별도 UNIQUE 컬럼으로 둔다. 대리키를 노출하면 내부 데이터량 추정이나 순차 추측 공격에 노출될 수 있어서다.
- 금액 컬럼은 부동소수점 오차를 피하기 위해 전부 NUMERIC(19,2)로 통일한다.
- ledger_entry, transaction, audit_log는 데이터가 계속 쌓이는 append-only 테이블이라 Phase 3에서 월별 range 파티셔닝을 적용해 조회 성능과 백업 효율을 확보한다.
- 실명번호, 연락처, 주소는 애플리케이션 레벨 암호화(AES-256-GCM)로 저장하고, DB 자체 암호화를 추가로 얹는 이중 방어를 권장한다.
- 잔액과 관련된 컬럼은 current_balance_cache와 hold_amount 두 개뿐이고, 출금 가능 금액은 항상 파생 계산한다. 저장하는 값의 수를 최소로 유지하는 것이 정합성 관리 비용을 낮춘다.

## 5. 요구사항명세서와의 정합성

v1.2에서 추가한 두 항목은 요구사항명세서에도 반영했다.

지급정지 금액과 출금 가능 금액의 정의는 요구사항명세서 1.3절 용어 정의와 FR-TXN-002 출금 처리에 들어갔다.

거래 상태 기계 확장은 요구사항명세서에 별도 항목으로 넣지 않았다. 상태 목록 자체가 FR-TXN-003과 FR-AUTH-003의 처리 절차에서 파생되는 구현 수준의 정의이고, API설계 문서가 이미 상태값을 응답 계약으로 노출하고 있어서 이 문서와 API설계 문서만 일치하면 충분하다고 판단했다.
