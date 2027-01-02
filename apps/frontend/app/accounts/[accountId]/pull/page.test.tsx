import "@testing-library/jest-dom";
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, mockAccountsApi, renderWithClient } from "@/lib/test-support";
import PullMoneyPage from "./page";

jest.mock("next/navigation", () => ({
  useParams: () => ({ accountId: "1" }),
  useRouter: () => ({ push: jest.fn(), back: jest.fn(), replace: jest.fn() }),
}));

const NOT_TRADABLE = "정지 또는 해지된 계좌는 거래할 수 없습니다.";

beforeEach(() => useAuthStore.setState({ customerId: "1", name: "김테스트" }));
afterEach(() => jest.restoreAllMocks());

async function openSourceSheet() {
  await userEvent.click(screen.getByRole("button", { name: /계좌를 선택해주세요/ }));
}

describe("가져오기의 출금 계좌", () => {
  it("다른 정상 계좌만 고를 수 있다", async () => {
    const closed = Array.from({ length: 21 }, (_, i) => fakeAccount(i + 100, "CLOSED", "0.00"));
    mockAccountsApi([fakeAccount(1), ...closed, fakeAccount(200, "SUSPENDED"), fakeAccount(300)]);
    renderWithClient(<PullMoneyPage />);
    await openSourceSheet();

    expect(await screen.findByText("110-000300-1")).toBeInTheDocument();
    expect(screen.getAllByText(/^110-\d{6}-1$/)).toHaveLength(1);
    expect(screen.queryByText(NOT_TRADABLE)).toBeNull();
  });

  it("받는 계좌가 정상이 아니면 안내하고 계좌를 골라도 버튼을 막는다", async () => {
    mockAccountsApi([fakeAccount(1, "SUSPENDED"), fakeAccount(2)]);
    renderWithClient(<PullMoneyPage />);

    expect(await screen.findByText(NOT_TRADABLE)).toBeInTheDocument();
    await openSourceSheet();
    await userEvent.click(screen.getByText("110-000002-1"));
    await userEvent.click(screen.getByRole("button", { name: /^가져올 금액/ }));
    await userEvent.click(screen.getByRole("button", { name: "전액" }));
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(screen.getByRole("button", { name: "가져오기" })).toBeDisabled();
  });

  it("불러오는 중에는 거래할 수 없는 계좌라고 하지 않는다", () => {
    jest.spyOn(apiClient, "get").mockReturnValue(new Promise(() => {}));
    renderWithClient(<PullMoneyPage />);

    expect(screen.getByText("불러오는 중...")).toBeInTheDocument();
    expect(screen.queryByText(NOT_TRADABLE)).toBeNull();
  });

  it("요청이 실패하면 거래할 수 없는 계좌라고 하지 않는다", async () => {
    jest.spyOn(apiClient, "get").mockRejectedValue(new Error("down"));
    renderWithClient(<PullMoneyPage />);

    expect(await screen.findByText("계좌 목록을 불러오지 못했습니다.")).toBeInTheDocument();
    expect(screen.queryByText(NOT_TRADABLE)).toBeNull();
  });
});
