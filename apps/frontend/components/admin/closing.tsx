import { StatusBadge } from "@/components/admin/parts";
import { kst } from "@/lib/admin/format";
import { CLOSING_STATUS, label } from "@/lib/admin/labels";
import type { components } from "@/types/api";

type Closing = components["schemas"]["AdminDailyClosing"];

/** 적용한 날에는 기초잔액과 마감이 같은 날짜로 둘 있어 이름과 시각으로 구분한다. */
export function closingName(closing: Closing) {
  return closing.type === "OPENING" ? `기초잔액 (${kst(closing.periodEnd)})` : closing.date;
}

export function ClosingStatus({ closing }: { closing: Closing }) {
  return (
    <StatusBadge value={closing.status}>
      {closing.type === "OPENING" ? "시작" : label(CLOSING_STATUS, closing.status)}
    </StatusBadge>
  );
}
