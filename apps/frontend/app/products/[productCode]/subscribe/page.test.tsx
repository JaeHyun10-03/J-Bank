import "@testing-library/jest-dom";
import { screen } from "@testing-library/react";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, mockAccountsApi, renderWithClient } from "@/lib/test-support";
import ProductSubscribePage from "./page";

jest.mock("next/navigation", () => ({
  useParams: () => ({ productCode: "j-farm" }),
  useRouter: () => ({ push: jest.fn(), back: jest.fn(), replace: jest.fn() }),
}));

const NO_ACCOUNT = "가입할 수 있는 계좌가 없습니다.";
const products = { "/products": { content: [{ productCode: "j-farm", productName: "J팜" }] } };

beforeEach(() => useAuthStore.setState({ customerId: "1", name: "김테스트" }));
afterEach(() => jest.restoreAllMocks());

describe("상품 가입의 출금 계좌", () => {
  it("해지 계좌가 한 페이지를 넘어도 정상 계좌만 나온다", async () => {
    const closed = Array.from({ length: 21 }, (_, i) => fakeAccount(i + 100, "CLOSED", "0.00"));
    mockAccountsApi([...closed, fakeAccount(200, "DORMANT"), fakeAccount(300)], products);
    renderWithClient(<ProductSubscribePage />);

    expect(await screen.findByText("110-000300-1")).toBeInTheDocument();
    expect(screen.getAllByText(/^110-\d{6}-1$/)).toHaveLength(1);
    expect(screen.queryByText(NO_ACCOUNT)).toBeNull();
  });

  it("정상 계좌가 없으면 안내한다", async () => {
    mockAccountsApi([fakeAccount(1, "CLOSED", "0.00")], products);
    renderWithClient(<ProductSubscribePage />);

    expect(await screen.findByText(NO_ACCOUNT)).toBeInTheDocument();
  });

  it("불러오는 중에는 계좌가 없다고 하지 않는다", () => {
    jest.spyOn(apiClient, "get").mockReturnValue(new Promise(() => {}));
    renderWithClient(<ProductSubscribePage />);

    expect(screen.getByText("불러오는 중...")).toBeInTheDocument();
    expect(screen.queryByText(NO_ACCOUNT)).toBeNull();
  });

  it("요청이 실패하면 계좌가 없다고 하지 않는다", async () => {
    jest.spyOn(apiClient, "get").mockRejectedValue(new Error("down"));
    renderWithClient(<ProductSubscribePage />);

    expect(await screen.findByText("계좌 목록을 불러오지 못했습니다.")).toBeInTheDocument();
    expect(screen.queryByText(NO_ACCOUNT)).toBeNull();
  });
});
