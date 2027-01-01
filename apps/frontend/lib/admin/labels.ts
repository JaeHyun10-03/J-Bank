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
};

export const TRANSACTION_STATUS: Record<string, string> = {
  PENDING: "처리 중",
  PENDING_OTP: "인증 대기",
  COMPLETED: "완료",
  CANCELLED: "취소",
  FAILED: "실패",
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

/** 서버에 새 값이 생겨도 빈칸 대신 그 값을 보인다. */
export function label(labels: Record<string, string>, value: string | null | undefined): string {
  return value ? labels[value] ?? value : "-";
}
