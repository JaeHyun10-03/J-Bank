import { AxiosError } from "axios";
import { getApiError } from "@/lib/api-error";

const MESSAGES: Record<string, string> = {
  COMMON_001_VALIDATION_FAILED: "입력값을 다시 확인해주세요.",
  COMMON_003_FORBIDDEN: "이 작업을 할 권한이 없어요.",
  COMMON_004_NOT_FOUND: "찾을 수 없어요. 번호를 다시 확인해주세요.",
  COMMON_005_CONFLICT: "그사이 다른 운영자가 처리했거나 상태가 바뀌었어요. 최신 상태를 확인해주세요.",
  COMMON_006_INTERNAL_ERROR: "서버에 오류가 났어요. 잠시 후 다시 시도해주세요.",
  COMMON_007_CSRF_TOKEN_INVALID: "로그인 정보가 바뀌었어요. 새로고침한 뒤 다시 시도해주세요.",
  COMMON_010_TOO_MANY_REQUESTS: "요청이 많아요. 1분 뒤 다시 시도해주세요.",
  COMMON_011_SERVICE_UNAVAILABLE: "지금은 처리할 수 없어요. 잠시 후 다시 시도해주세요.",
  ACC_007_INVALID_STATUS_TRANSITION: "계좌 상태가 바뀌어 할 수 없어요. 최신 상태를 확인해주세요.",
  ACC_011_DUPLICATE_LOGIN_ID: "이미 있는 아이디예요. 목록에서 확인하거나 다른 아이디를 써주세요.",
  ACC_015_RELEASE_APPROVAL_REQUIRED: "정상으로 되돌리려면 해제를 요청하고 다른 운영자의 승인을 받아야 해요.",
  ACC_016_SELF_APPROVAL_NOT_ALLOWED: "본인이 요청한 해제는 승인할 수 없어요.",
  AUTH_001_INVALID_CREDENTIALS: "아이디 또는 비밀번호가 맞지 않아요.",
  AUTH_002_ACCOUNT_LOCKED: "비밀번호를 여러 번 틀려 잠겼어요. 30분 뒤 다시 시도하거나 관리자에게 초기화를 요청해주세요.",
  AUTH_008_CURRENT_PASSWORD_MISMATCH: "현재 비밀번호가 맞지 않아요.",
};

/** 요청이 처리됐는지 알 수 없는 실패. 응답이 끊겼거나 중간 서버가 대신 답했다. */
export function isUnknownOutcome(error: unknown): boolean {
  return error instanceof AxiosError && !getApiError(error)?.code;
}

function knownMessage(error: unknown): string | undefined {
  return MESSAGES[getApiError(error)?.code ?? ""];
}

/** 조회에 실패했을 때의 문구. */
export function adminErrorMessage(error: unknown): string {
  return knownMessage(error) ?? "불러오지 못했어요. 잠시 후 다시 시도해주세요.";
}

/** 바꾸는 요청이 실패했을 때의 문구. 결과를 모르면 실패했다고 단정하지 않는다. */
export function actionErrorMessage(error: unknown): string {
  return isUnknownOutcome(error)
    ? "응답을 받지 못해 처리됐는지 알 수 없어요. 다시 누르기 전에 최신 상태를 확인해주세요."
    : knownMessage(error) ?? "처리하지 못했어요. 최신 상태를 확인해주세요.";
}
