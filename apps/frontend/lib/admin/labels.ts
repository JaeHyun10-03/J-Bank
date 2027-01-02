import type { components } from "@/types/api";

type Schemas = components["schemas"];

export type Operator = Required<Schemas["OperatorProfileResponse"]>;
export type Role = Operator["role"];

export const ROLE: Record<Role, string> = {
  VIEWER: "조회",
  PROCESSOR: "처리",
  ADMIN: "관리자",
  DEMO: "체험",
};

export const ACCOUNT_STATUS: Record<string, string> = {
  ACTIVE: "정상",
  SUSPENDED: "정지",
  DORMANT: "휴면",
  CLOSED: "해지",
};

export const CUSTOMER_STATUS: Record<string, string> = {
  ACTIVE: "정상",
  DORMANT: "휴면",
  CLOSED: "해지",
};

export const KYC_GRADE: Record<string, string> = {
  GENERAL: "일반",
  CDD: "고객확인",
  EDD: "강화된 고객확인",
};

export const RISK_LEVEL: Record<string, string> = { LOW: "낮음", MEDIUM: "보통", HIGH: "높음" };

export const RELEASE_STATUS: Record<string, string> = {
  PENDING: "승인 대기",
  APPROVED: "승인",
  REJECTED: "반려",
  CANCELLED: "취소",
};

export const CASE_STATUS: Record<string, string> = {
  OPEN: "미확인",
  INVESTIGATING: "확인 중",
  CLEARED: "정상",
  CONFIRMED: "의심 확정",
};

export const FDS_RULE: Record<string, string> = {
  SINGLE_TRANSACTION_THRESHOLD_EXCEEDED: "단일 거래 금액 초과",
  RAPID_REPEATED_TRANSFER: "짧은 시간 반복 이체",
  LATE_NIGHT_HIGH_VALUE_TRANSFER: "심야 고액 이체",
};

export const TRANSACTION_TYPE: Record<string, string> = {
  DEPOSIT: "입금",
  WITHDRAWAL: "출금",
  TRANSFER: "이체",
  INTEREST: "이자",
  MATURITY_PRINCIPAL: "만기 원금",
  SUBSCRIPTION: "상품 가입",
};

export const TRANSACTION_STATUS: Record<string, string> = {
  PENDING: "처리 중",
  PENDING_OTP: "인증 대기",
  COMPLETED: "완료",
  CANCELLED: "취소",
  FAILED: "실패",
};

export const BATCH_JOB: Record<string, string> = {
  INTEREST_MATURITY: "만기·이자 지급",
  LEDGER_RECONCILIATION: "원장 대사",
  CTR_DETECTION: "고액현금거래 탐지",
  FDS_DETECTION: "이상거래 탐지",
};

export const BATCH_STATUS: Record<string, string> = {
  RUNNING: "실행 중",
  STALLED: "멈춘 것 같음",
  SUCCEEDED: "성공",
  NOT_CHECKED: "건너뜀",
  FAILED: "실패",
  ABANDONED: "중단됨",
};

export const CTR_STATUS: Record<string, string> = {
  PENDING: "대기",
  LOGGED: "기록함(보내지 않음)",
};

export const LOG_SOURCE: Record<string, string> = {
  SERVER: "서버",
  REQUEST: "요청 기록",
  BATCH: "배치",
  DATABASE: "DB",
};

export const LOG_LEVEL: Record<string, string> = {
  ERROR: "오류",
  WARN: "경고",
  INFO: "정보",
  DEBUG: "디버그",
  TRACE: "추적",
};

export const ACTOR: Record<string, string> = {
  CUSTOMER: "고객",
  OPERATOR: "운영자",
  SYSTEM: "시스템",
};

export const AUDIT_TARGET: Record<string, string> = {
  CUSTOMER: "고객",
  ACCOUNT: "계좌",
  TRANSACTION: "거래",
  OPERATOR: "운영자",
  SUSPICIOUS_TRANSACTION: "이상거래",
  LIST: "목록",
};

export const AUDIT_EVENT: Record<string, string> = {
  TRANSFER_COMPLETED: "이체",
  DEPOSIT_COMPLETED: "입금",
  WITHDRAWAL_COMPLETED: "출금",
  INTEREST_PAID: "이자 지급",
  MATURITY_PRINCIPAL_PAID: "만기 원금 지급",
  ACCOUNT_STATUS_CHANGED: "계좌 상태 변경",
  RELEASE_REQUESTED: "해제 요청",
  RELEASE_REJECTED: "해제 반려",
  RELEASE_CANCELLED: "해제 요청 취소",
  SUSPICIOUS_CASE_CHANGED: "이상거래 처리",
  OPERATOR_CHANGED: "운영자 변경",
  PERSONAL_DATA_VIEWED: "개인정보 열람",
  LOGIN_SUCCEEDED: "로그인 성공",
  LOGIN_FAILED: "로그인 실패",
  LOGIN_LOCKED: "로그인 잠금",
  CUSTOMER_GRADE_CHANGED: "고객 등급 변경",
};

const AUDIT_DETAIL: Record<string, string> = {
  amount: "금액",
  accountId: "계좌",
  fromAccountId: "보낸 계좌",
  toAccountId: "받은 계좌",
  previousStatus: "바꾸기 전",
  newStatus: "바꾼 뒤",
  reason: "사유",
  releaseRequestId: "해제 요청 번호",
  requestedBy: "요청한 운영자",
  change: "바꾼 것",
  previousRole: "바꾸기 전 역할",
  newRole: "새 역할",
  failureCount: "실패 횟수",
  screen: "화면",
  count: "건수",
  previousKycGrade: "바꾸기 전 등급",
  newKycGrade: "새 등급",
  previousAmlRiskLevel: "바꾸기 전 위험",
  newAmlRiskLevel: "새 위험",
};

const VIEWED_SCREEN: Record<string, string> = {
  CUSTOMER_SEARCH: "고객 검색",
  CUSTOMER_DETAIL: "고객 상세",
  ACCOUNT_DETAIL: "계좌 상세",
  ACCOUNT_TRANSACTIONS: "계좌 거래내역",
  SUSPICIOUS_TRANSACTIONS: "이상거래",
  RELEASE_REQUESTS: "해제 요청",
  CTR_REPORTS: "고액현금거래",
  SERVER_LOG: "서버 로그",
};

const OPERATOR_CHANGE: Record<string, string> = {
  CREATED: "추가",
  ROLE: "역할",
  ENABLED: "다시 사용",
  DISABLED: "중지",
  PASSWORD_RESET: "비밀번호 초기화",
  PASSWORD_CHANGED: "비밀번호 변경",
};

/** 감사로그 상세 한 줄의 이름과 값. 상태 이름은 이상거래와 계좌가 서로 다른 목록이라 사건을 함께 본다. */
export function auditDetail(
  eventType: string | undefined,
  name: string,
  value: unknown,
): [string, string] {
  const status = eventType === "SUSPICIOUS_CASE_CHANGED" ? CASE_STATUS : ACCOUNT_STATUS;
  const values: Record<string, Record<string, string>> = {
    previousStatus: status,
    newStatus: status,
    previousRole: ROLE,
    newRole: ROLE,
    change: OPERATOR_CHANGE,
    screen: VIEWED_SCREEN,
    previousKycGrade: KYC_GRADE,
    newKycGrade: KYC_GRADE,
    previousAmlRiskLevel: RISK_LEVEL,
    newAmlRiskLevel: RISK_LEVEL,
  };
  const text = value === null || value === undefined ? "-" : String(value);
  return [label(AUDIT_DETAIL, name), values[name]?.[text] ?? text];
}

/** 서버에 새 값이 생겨도 빈칸 대신 그 값을 보인다. */
export function label(labels: Record<string, string>, value: string | null | undefined): string {
  return value ? labels[value] ?? value : "-";
}
