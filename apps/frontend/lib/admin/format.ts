import { formatWon } from "@/lib/format";

// 운영자가 어느 나라의 기기를 쓰든 은행의 시각(KST)으로 보인다. 감사 기록은 초까지 필요하다.
const TIME = new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Asia/Seoul",
  dateStyle: "short",
  timeStyle: "medium",
});
const TIME_MILLIS = new Intl.DateTimeFormat("sv-SE", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  minute: "2-digit",
  second: "2-digit",
  fractionalSecondDigits: 3,
});
const DATE = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" });
const DAY_MS = 24 * 60 * 60 * 1000;

/** "2026-12-29 14:03:05" */
export function kst(value: string | null | undefined): string {
  return value ? TIME.format(new Date(value)) : "-";
}

/** "2026-12-29 14:03:05,123". 로그는 한 요청 안의 순서를 알아야 한다. */
export function kstMillis(value: string | null | undefined): string {
  return value ? TIME_MILLIS.format(new Date(value)) : "-";
}

/** 날짜·시각 입력칸(datetime-local)에 넣는 값. KST다. */
export function toKstInput(time: number): string {
  return TIME.format(new Date(time)).replace(" ", "T");
}

/** 날짜·시각 입력칸의 값을 서버에 보낼 시각으로 바꾼다. 비어 있거나 시각이 아니면 undefined. */
export function fromKstInput(value: string): string | undefined {
  const time = `${value}${value.length === 16 ? ":00" : ""}+09:00`;
  return Number.isNaN(Date.parse(time)) ? undefined : time;
}

/** 서버는 금액을 정밀도를 지키려고 문자열로 준다. */
export function won(value: number | string | null | undefined): string {
  return value === null || value === undefined ? "-" : formatWon(Number(value));
}

/** 오늘(KST)에서 며칠 전의 날짜. 날짜 입력칸의 형식이다. */
export function kstDate(daysAgo = 0): string {
  return DATE.format(new Date(Date.now() - daysAgo * DAY_MS));
}

/** 그날(KST)이 시작하는 시각. 비어 있거나 날짜가 아니면 undefined. */
export function startOfDay(date: string | undefined): string | undefined {
  return isDate(date) ? `${date}T00:00:00+09:00` : undefined;
}

/** 그날이 끝나는 시각. 서버의 기간은 끝 시각을 포함하지 않아 다음 날의 시작을 쓴다. */
export function endOfDay(date: string | undefined): string | undefined {
  if (!isDate(date)) return undefined;
  return startOfDay(DATE.format(new Date(Date.parse(`${date}T00:00:00+09:00`) + DAY_MS)));
}

/** 시작일부터 끝일까지의 날 수. 둘 중 하나라도 없으면 null. */
export function daysBetween(from: string | undefined, to: string | undefined): number | null {
  if (!isDate(from) || !isDate(to)) return null;
  return (Date.parse(to) - Date.parse(from)) / DAY_MS + 1;
}

function isDate(date: string | undefined): date is string {
  return !!date && /^\d{4}-\d{2}-\d{2}$/.test(date) && !Number.isNaN(Date.parse(date));
}
