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
  TERMINATED_PRINCIPAL: "중도해지 원금",
  UNPAID_PRINCIPAL: "미지급 원금",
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
  DAILY_CLOSING: "일마감",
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

export const GL_ACCOUNT: Record<string, string> = {
  CASH: "현금",
  DEMAND_DEPOSIT: "보통예금",
  TRANSFER_CLEARING: "이체 미결제",
  TIME_DEPOSIT: "정기예금",
  INTEREST_EXPENSE: "이자비용",
  WITHHOLDING_TAX: "세금 예수금",
  UNPAID_PRINCIPAL: "미지급 원금",
  RETAINED_EARNINGS: "이월 손익",
  SUSPENSE: "원인 미상 차액",
};

export const ENTRY_TYPE: Record<string, string> = { DEBIT: "차변", CREDIT: "대변" };

export const CLOSING_STATUS: Record<string, string> = { CLOSED: "마감", BLOCKED: "막힘" };

export const CLOSING_BLOCK_REASON: Record<string, string> = {
  MISMATCHED_ENTRIES: "고객 원장과 은행 쪽 기록이 맞지 않는 거래가 있어 마감하지 못했어요.",
  UNBALANCED: "거래마다의 확인은 통과했지만 모든 계정의 차변과 대변의 합이 달라 마감하지 못했어요.",
  CLOSED_PERIOD_CHANGED:
    "이미 마감한 날의 기록이 바뀌었거나 백업에서 되살린 장부라 마감하지 못했어요.",
};

export const CLOSING_MISMATCH: Record<string, string> = {
  MISSING_BANK_ENTRY: "은행 쪽 기록이 없음",
  MISSING_CUSTOMER_ENTRY: "고객 원장이 없음",
  DIFFERENT_BANK_ENTRY: "은행 쪽 기록이 고객 원장과 다름",
  DIFFERENT_WITHHOLDING_TAX: "이자에서 뗀 세금이 지급 기록과 다름",
  DUPLICATE_CUSTOMER_ENTRY: "고객 원장이 둘 이상",
  TRANSFER_HAS_BANK_ENTRY: "이체에 은행 쪽 기록이 있음",
  TRANSFER_WITHOUT_DEBIT: "보낸 계좌의 원장이 없음",
  TRANSFER_WITHOUT_PENDING_CREDIT: "입금 대기가 없음",
  TRANSFER_DIFFERENT_AMOUNT: "보낸 금액과 받을 금액이 다름",
  TRANSFER_WITHOUT_CREDIT: "반영했다는데 받는 계좌의 원장이 없음",
  TRANSFER_CREDIT_NOT_MARKED: "받는 계좌의 원장은 있는데 반영 표시가 없음",
  TRANSFER_DUPLICATE_ENTRY: "이체의 원장이 둘 이상",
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
  PRODUCT_CONTRACT: "상품 계약",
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
  CONTRACT_TERMINATED: "중도해지",
  UNPAID_AMOUNT_PAID: "미지급금 지급",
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
  principal: "원금",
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
