import "@testing-library/jest-dom";
import { screen, within } from "@testing-library/react";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, mockAccountsApi, renderWithClient } from "@/lib/test-support";
import HomePage from "./page";

jest.mock("next/navigation", () => ({
  useRouter: () => ({ push: jest.fn() }),
  usePathname: () => "/",
}));

beforeEach(() => useAuthStore.setState({ customerId: "1", name: "김테스트" }));
afterEach(() => jest.restoreAllMocks());

function transferLinks() {
  return screen
    .queryAllByRole("link", { name: /^이체/ })
    .map((link) => link.getAttribute("href"));
}

describe("홈의 계좌 선택", () => {
  it("해지·정지 계좌가 앞에 있어도 첫 정상 계좌가 대표다", async () => {
    mockAccountsApi([
      fakeAccount(1, "CLOSED", "0.00"),
      fakeAccount(2, "SUSPENDED"),
      fakeAccount(3),
      fakeAccount(4),
    ]);
    renderWithClient(<HomePage />);

    expect(await screen.findByText("입출금통장 110-000003-1")).toBeInTheDocument();
    expect(transferLinks()).toEqual(["/accounts/3/transfer", "/accounts/4/transfer"]);
  });

  it("해지 계좌는 홈 어디에도 보이지 않는다", async () => {
    mockAccountsApi([fakeAccount(1), fakeAccount(2, "CLOSED", "0.00")]);
    renderWithClient(<HomePage />);

    await screen.findByText("입출금통장 110-000001-1");
    expect(screen.queryByText(/110-000002-1/)).toBeNull();
  });

  it("해지 계좌가 한 페이지를 넘어도 정상 계좌가 대표로 나온다", async () => {
    const closed = Array.from({ length: 21 }, (_, i) => fakeAccount(i + 1, "CLOSED", "0.00"));
    mockAccountsApi([...closed, fakeAccount(30)]);
    renderWithClient(<HomePage />);

    expect(await screen.findByText("입출금통장 110-000030-1")).toBeInTheDocument();
  });

  it("정지·휴면 계좌는 잔액과 상태를 보이고 이체 버튼은 없다", async () => {
    mockAccountsApi([
      fakeAccount(1),
      fakeAccount(2, "SUSPENDED", "5000.00"),
      fakeAccount(3, "DORMANT", "7000.00"),
    ]);
    renderWithClient(<HomePage />);

    const suspended = (await screen.findByText("110-000002-1")).closest("li")!;
    expect(within(suspended).getByText("정지")).toBeInTheDocument();
    expect(within(suspended).getByText("5,000원")).toBeInTheDocument();
    const dormant = screen.getByText("110-000003-1").closest("li")!;
    expect(within(dormant).getByText("휴면")).toBeInTheDocument();
    expect(within(dormant).getByText("7,000원")).toBeInTheDocument();
    expect(transferLinks()).toEqual(["/accounts/1/transfer"]);
  });

  it("정상 계좌가 없으면 안내와 개설 버튼, 정지 계좌를 함께 보인다", async () => {
    mockAccountsApi([fakeAccount(1, "SUSPENDED", "5000.00")]);
    renderWithClient(<HomePage />);

    expect(await screen.findByText("거래할 수 있는 계좌가 없습니다.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "계좌 개설하기" })).toBeInTheDocument();
    expect(screen.getByText("110-000001-1")).toBeInTheDocument();
    expect(transferLinks()).toEqual([]);
  });

  it("계좌가 하나도 없으면 기존 안내를 보인다", async () => {
    mockAccountsApi([]);
    renderWithClient(<HomePage />);

    expect(await screen.findByText("보유한 계좌가 없습니다.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "계좌 개설하기" })).toBeInTheDocument();
  });

  it("목록 요청이 실패하면 계좌가 없다고 하지 않는다", async () => {
    jest.spyOn(apiClient, "get").mockRejectedValue(new Error("down"));
    renderWithClient(<HomePage />);

    expect(await screen.findByText("계좌 목록을 불러오지 못했습니다.")).toBeInTheDocument();
    expect(screen.queryByText("보유한 계좌가 없습니다.")).toBeNull();
  });
});
