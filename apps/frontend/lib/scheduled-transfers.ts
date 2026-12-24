import { formatWon } from "@/lib/format";
import type { components } from "@/types/api";

export type ScheduledTransfer = components["schemas"]["ScheduledTransferResponse"];
export type ScheduledRun = components["schemas"]["ScheduledTransferRunResponse"];
export type RepeatType = "ONCE" | "MONTHLY";

/** 목록·상세를 한꺼번에 갱신할 때 쓰는 키 앞부분. */
export function scheduledTransfersKey(customerId: string | null) {
  return ["scheduled-transfers", customerId] as const;
}

export const CLOSED_DAY_NOTICE =
  "예정일 오전 9시부터 보내요. 주말처럼 서버가 꺼진 날이면 다음 운영일에 보내요.";

const DAY_MS = 86_400_000;

/** 한국 날짜로 오늘(yyyy-mm-dd). 서버가 한국 날짜로 판단하므로 브라우저 시간대를 쓰지 않는다. */
export function todayInSeoul(now = new Date()): string {
  return new Date(now.getTime() + 9 * 3_600_000).toISOString().slice(0, 10);
}

/** 고를 수 있는 시작일. 서버 규칙과 같이 내일부터 1년 뒤까지다. */
export function startDateRange(today = todayInSeoul()): { min: string; max: string } {
  const min = new Date(Date.parse(`${today}T00:00:00Z`) + DAY_MS).toISOString().slice(0, 10);
  const [year, month, day] = today.split("-").map(Number);
  return { min, max: dateIn(year + 1, month, day) };
}

/** month는 1부터이고 12를 넘으면 다음 해로 넘어간다. 그 달에 없는 날이면 말일이다. */
function dateIn(year: number, month: number, day: number): string {
  const lastDay = new Date(Date.UTC(year, month, 0)).getUTCDate();
  return new Date(Date.UTC(year, month - 1, Math.min(day, lastDay))).toISOString().slice(0, 10);
}

/** 첫 실행일. 확인 화면에 미리 보여주려고 서버(ScheduledTransferDates)와 같은 규칙으로 계산한다. */
export function firstDueDate(repeatType: RepeatType, startDate: string, dayOfMonth: number): string {
  if (repeatType === "ONCE") return startDate;
  const [year, month] = startDate.split("-").map(Number);
  const first = dateIn(year, month, dayOfMonth);
  return first < startDate ? dateIn(year, month + 1, dayOfMonth) : first;
}

/** "2027-01-25" -> "2027년 1월 25일" */
export function formatDate(date: string | null | undefined): string {
  if (!date) return "-";
  const [year, month, day] = date.split("-").map(Number);
  return `${year}년 ${month}월 ${day}일`;
}

export function repeatLabel(
  repeatType: string | undefined,
  dayOfMonth: number | null | undefined,
): string {
  if (repeatType !== "MONTHLY") return "한 번만";
  return (dayOfMonth ?? 0) > 28 ? `매달 ${dayOfMonth}일 (없는 달은 말일)` : `매달 ${dayOfMonth}일`;
}

export const SCHEDULE_STATUS_LABEL: Record<string, string> = {
  PENDING_OTP: "인증 대기",
  ACTIVE: "진행 중",
  COMPLETED: "완료",
  CANCELLED: "취소됨",
};

export const RUN_STATUS_LABEL: Record<string, string> = {
  SUCCEEDED: "보냄",
  RETRYING: "재시도 대기",
  FAILED: "실패",
  CANCELLED: "취소됨",
};

const FAILURE_REASON: Record<string, string> = {
  TXN_001_INSUFFICIENT_BALANCE: "잔액이 부족했어요",
  TXN_004_COUNTERPARTY_ACCOUNT_INVALID: "받는 계좌를 쓸 수 없는 상태였어요",
  TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND: "받는 계좌를 찾을 수 없었어요",
  ACC_009_ACCOUNT_STATUS_INVALID: "출금 계좌를 쓸 수 없는 상태였어요",
};

export function failureReason(code: string | null | undefined): string | null {
  if (!code) return null;
  return FAILURE_REASON[code] ?? "일시적인 오류가 있었어요";
}

/** 목록과 상세의 제목. */
export function scheduleTitle(item: ScheduledTransfer): string {
  return `${item.recipientName}님에게 ${formatWon(item.amount)}`;
}
