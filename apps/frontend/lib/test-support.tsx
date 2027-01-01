import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { apiClient } from "@/lib/api-client";

/** 화면 테스트 전용. 계좌 목록 API를 흉내 낸다 — 서버처럼 status로 걸러 첫 페이지만 돌려준다. */
export type FakeAccount = {
  accountId: string;
  accountNumber: string;
  status: "ACTIVE" | "SUSPENDED" | "DORMANT" | "CLOSED";
  balance: string;
  holdAmount: string;
  availableBalance: string;
};

export function fakeAccount(
  accountId: number,
  status: FakeAccount["status"] = "ACTIVE",
  balance = "10000.00",
): FakeAccount {
  return {
    accountId: String(accountId),
    accountNumber: `110-${String(accountId).padStart(6, "0")}-1`,
    status,
    balance,
    holdAmount: "0.00",
    availableBalance: balance,
  };
}

type Config = { params?: { status?: unknown; page?: number; size?: number } };

export function mockAccountsApi(accounts: FakeAccount[], others: Record<string, unknown> = {}) {
  return jest.spyOn(apiClient, "get").mockImplementation(async (url: string, config?: Config) => {
    if (url in others) return { data: { data: others[url] } };
    if (!url.endsWith("/accounts")) throw new Error(`unexpected request: ${url}`);
    const { status, page = 0, size = 20 } = config?.params ?? {};
    // axios는 배열을 status[]=로 보내 백엔드가 읽지 못한다. 쉼표로 이은 문자열만 필터로 인정한다.
    const wanted = typeof status === "string" ? status.split(",") : null;
    const matched = accounts.filter((a) => !wanted || wanted.includes(a.status));
    return { data: { data: { content: matched.slice(page * size, (page + 1) * size) } } };
  });
}

export function renderWithClient(ui: ReactElement) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return { client, ...render(<QueryClientProvider client={client}>{ui}</QueryClientProvider>) };
}
