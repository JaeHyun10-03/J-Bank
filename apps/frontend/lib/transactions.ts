import { useInfiniteQuery } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import type { components } from "@/types/api";

export type Transaction = components["schemas"]["TransactionSummaryResponse"];
type ApiResponseTransactions =
  components["schemas"]["ApiResponsePageResponseTransactionSummaryResponse"];

export type TransactionFilter = { type: string; from: string; to: string };

const PAGE_SIZE = 20;

/** 날짜 칸의 값(yyyy-mm-dd)은 한국 날짜다. 브라우저의 시간대와 상관없이 그 날의 처음과 끝으로 바꾼다. */
export function dayStart(date: string): string | undefined {
  return date ? `${date}T00:00:00+09:00` : undefined;
}

export function dayEnd(date: string): string | undefined {
  return date ? `${date}T23:59:59.999999+09:00` : undefined;
}

/** 한 계좌의 거래내역을 최신순으로 이어서 불러온다. */
export function useTransactions(accountId: string, { type, from, to }: TransactionFilter) {
  return useInfiniteQuery({
    queryKey: ["transactions", accountId, type, from, to],
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      const response = await apiClient.get<ApiResponseTransactions>(
        `/accounts/${accountId}/transactions`,
        {
          params: {
            type: type === "ALL" ? undefined : type,
            from: dayStart(from),
            to: dayEnd(to),
            page: pageParam,
            size: PAGE_SIZE,
          },
        },
      );
      return response.data.data;
    },
    getNextPageParam: (last) => {
      const next = (last?.page ?? 0) + 1;
      return next < (last?.totalPages ?? 0) ? next : undefined;
    },
    enabled: !!accountId && !(from && to && from > to),
  });
}

/** 보는 동안 새 거래가 생기면 쪽이 밀려 같은 거래가 두 번 올 수 있다. 처음 것만 남긴다. */
export function uniqueTransactions(pages: ({ content?: Transaction[] } | undefined)[]) {
  const byId = new Map<string, Transaction>();
  for (const tx of pages.flatMap((page) => page?.content ?? [])) {
    const id = tx.transactionId ?? "";
    if (!byId.has(id)) byId.set(id, tx);
  }
  return Array.from(byId.values());
}

const dayFormatter = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "long",
  day: "numeric",
  weekday: "short",
});
const timeFormatter = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  hour: "2-digit",
  minute: "2-digit",
  hour12: false,
});

function happenedAt(tx: Transaction): Date | null {
  const value = tx.processedAt ?? tx.createdAt;
  return value ? new Date(value) : null;
}

export function transactionTime(tx: Transaction): string {
  const at = happenedAt(tx);
  return at ? timeFormatter.format(at) : "";
}

/** 받은 순서를 바꾸지 않고, 이어진 같은 날(한국 시간)끼리 묶는다. */
export function groupByDay(transactions: Transaction[]) {
  const groups: { day: string; items: Transaction[] }[] = [];
  for (const tx of transactions) {
    const at = happenedAt(tx);
    const day = at ? dayFormatter.format(at) : "날짜 없음";
    const last = groups[groups.length - 1];
    if (last?.day === day) last.items.push(tx);
    else groups.push({ day, items: [tx] });
  }
  return groups;
}
