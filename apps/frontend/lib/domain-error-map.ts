import type { components } from "@/types/api";

type ErrorDetail = components["schemas"]["ErrorDetail"];

type DomainErrorEntry = {
  /** 값이 있으면 해당 RHF 필드에 붙여야 하는 에러, 없으면 화면 전체에 뜨는 알림. */
  field?: string;
  message: string;
};

/**
 * API설계 2.7절 공통 에러코드 중 고객 화면에서 실제로 돌아오는 코드만 다룬다.
 * 새 화면에서 새 코드가 필요해지면 여기에 추가한다.
 */
const DOMAIN_ERROR_MAP: Record<string, DomainErrorEntry> = {
  COMMON_001_VALIDATION_FAILED: { message: "입력값을 다시 확인해주세요." },
  COMMON_005_CONFLICT: { message: "이미 처리 중이거나 끝난 요청입니다. 거래내역을 확인해주세요." },
  COMMON_006_INTERNAL_ERROR: { message: "일시적인 오류가 발생했습니다. 잠시 후 다시 시도해주세요." },
  COMMON_010_TOO_MANY_REQUESTS: { message: "요청이 많습니다. 잠시 후 다시 시도해주세요." },
  COMMON_011_SERVICE_UNAVAILABLE: { message: "지금은 처리할 수 없습니다. 잠시 후 다시 시도해주세요." },
  ACC_009_ACCOUNT_STATUS_INVALID: { message: "정지 또는 해지된 계좌는 거래할 수 없습니다." },
  TXN_001_INSUFFICIENT_BALANCE: { field: "amount", message: "출금 가능 금액을 초과했습니다." },
  TXN_002_SAME_ACCOUNT_TRANSFER: {
    field: "toAccountNumber",
    message: "출금 계좌와 동일한 계좌로는 이체할 수 없습니다.",
  },
  TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND: {
    field: "toAccountNumber",
    message: "계좌번호를 다시 확인해주세요.",
  },
  TXN_004_COUNTERPARTY_ACCOUNT_INVALID: {
    field: "toAccountNumber",
    message: "상대 계좌를 이용할 수 없습니다.",
  },
  TXN_005_TRANSACTION_NOT_PENDING: { message: "이미 완료되었거나 취소된 거래입니다." },
  AUTH_004_OTP_MISMATCH: { field: "otpCode", message: "인증번호가 일치하지 않습니다." },
  AUTH_005_OTP_EXPIRED: {
    message: "인증 시간이 만료되어 지급정지가 해제됐습니다. 이체를 다시 시도해주세요.",
  },
  AUTH_006_PHONE_VERIFICATION_REQUIRED: { message: "휴대폰 인증을 다시 받아주세요." },
  ACC_005_CDD_NOT_COMPLETED: { message: "고객확인 절차가 끝나지 않아 계좌를 개설할 수 없습니다." },
  ACC_006_CUSTOMER_STATUS_INVALID: { message: "정지 또는 해지된 고객은 계좌를 개설할 수 없습니다." },
  PRD_001_MIN_AMOUNT_NOT_MET: {
    field: "subscriptionAmount",
    message: "최소 가입금액에 미달합니다.",
  },
  PRD_002_PRODUCT_NOT_AVAILABLE: { message: "판매가 중지된 상품입니다." },
  PRD_003_CONTRACT_ENDED: { message: "이미 끝난 계약입니다. 내 가입상품에서 받은 금액을 확인해주세요." },
  PRD_004_CONTRACT_MATURED: {
    message: "만기일이 된 계약은 중도해지할 수 없습니다. 만기 금액으로 지급해드려요.",
  },
  PRD_005_PAYOUT_ON_HOLD: {
    message: "가입금을 확인해야 해서 지급을 보류하고 있습니다. 고객센터에 문의해주세요.",
  },
  PRD_006_PAYOUT_AMOUNT_CHANGED: {
    message: "그사이 받을 금액이 바뀌었습니다. 새 금액을 확인하고 다시 눌러주세요.",
  },
  PRD_007_NO_UNPAID_AMOUNT: {
    message: "받지 못한 돈이 없는 계약입니다. 내 가입상품을 확인해주세요.",
  },
  ACC_008_BALANCE_NOT_ZERO: { message: "잔액을 0원으로 만든 후 다시 시도해주세요." },
  ACC_010_HOLD_AMOUNT_REMAINS: {
    message: "인증 대기 중인 이체가 있습니다. 완료하거나 취소한 후 다시 시도해주세요.",
  },
  ACC_012_PENDING_CREDIT_EXISTS: {
    message: "처리 중인 입금이 있습니다. 잠시 후 다시 시도해주세요.",
  },
  ACC_013_ACTIVE_CONTRACT_EXISTS: {
    message: 
      "가입 중인 상품이 있어 해지할 수 없습니다. 상품을 중도해지하거나 만기 후 다시 시도해주세요. 상품을 해지할 수 없으면 고객센터에 문의해주세요.",
  },
  ACC_014_SCHEDULED_TRANSFER_EXISTS: {
    message: "진행 중인 예약·자동이체가 있습니다. 먼저 취소해주세요.",
  },
  SCH_001_LIMIT_EXCEEDED: {
    message: "예약·자동이체는 20건까지 등록할 수 있습니다. 쓰지 않는 예약을 취소해주세요.",
  },
};

export function resolveDomainError(error: ErrorDetail | undefined): DomainErrorEntry {
  if (!error?.code) {
    return { message: "요청을 처리하지 못했습니다. 잠시 후 다시 시도해주세요." };
  }
  return DOMAIN_ERROR_MAP[error.code] ?? { message: error.message ?? "요청을 처리하지 못했습니다." };
}
