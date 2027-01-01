import { useInfiniteQuery } from "@tanstack/react-query";
import { adminClient } from "./client";

type Page<T> = { content?: T[]; nextCursor?: string | null };

/** 공통 응답에서 data만 꺼낸다. */
export async function getData<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  const response = await adminClient.get<{ data: T }>(url, { params });
  return response.data.data;
}

/**
 * 커서로 이어 받는 목록. 조건이 key에 들어 있어, 늦게 온 앞 조건의 응답이 지금 조건의 목록을 덮지 않는다.
 */
export function useCursorList<T>(
  key: readonly unknown[],
  fetchPage: (cursor: string | undefined) => Promise<Page<T>>,
  options: { enabled?: boolean; retry?: false } = {},
) {
  const query = useInfiniteQuery({
    queryKey: key,
    queryFn: ({ pageParam }) => fetchPage(pageParam),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    ...options,
  });
  return { ...query, rows: query.data?.pages.flatMap((page) => page.content ?? []) ?? [] };
}
