import type { ReactElement } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render } from "@testing-library/react";
import { AxiosError, type AxiosResponse } from "axios";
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

/** 서버가 돌려준 거절. getApiError는 axios 오류의 response.data.error를 읽는다. */
export function apiError(status: number, code: string, message = "서버 문구") {
  return new AxiosError("실패", undefined, undefined, undefined, {
    status,
    data: { success: false, error: { code, message } },
  } as AxiosResponse);
}

/** 응답이 오기 전에 끊긴 요청. 처리됐는지 알 수 없다. */
export function networkError() {
  return new AxiosError("Network Error");
}

/** 시험이 정한 때에 도착하는 응답. 그 사이 화면을 떠나거나 내용을 바꾸는 상황을 만든다. */
export function lateResponse() {
  let answer: (value: unknown) => void = () => {};
  const promise = new Promise((resolve) => (answer = resolve));
  return { promise, answer };
}

/** 브라우저 뒤로·앞으로가기. 주소가 먼저 바뀌고 화면은 아직 남아 있는 순간을 만든다. */
export function browserMoveTo(path: string) {
  window.history.replaceState(null, "", path);
  window.dispatchEvent(new PopStateEvent("popstate"));
}

export function ok(data: unknown) {
  return { data: { success: true, data } };
}
