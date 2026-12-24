import "@testing-library/jest-dom";
import { screen } from "@testing-library/react";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, mockAccountsApi, renderWithClient } from "@/lib/test-support";
import TransferInputPage from "./page";

jest.mock("next/navigation", () => ({
  useParams: () => ({ accountId: "1" }),
  useRouter: () => ({ push: jest.fn(), back: jest.fn(), replace: jest.fn() }),
}));

beforeEach(() => useAuthStore.setState({ customerId: "1", name: "김테스트" }));
afterEach(() => jest.restoreAllMocks());

it("송금 입력의 내 계좌에는 다른 정상 계좌만 나온다", async () => {
  const closed = Array.from({ length: 21 }, (_, i) => fakeAccount(i + 100, "CLOSED", "0.00"));
  mockAccountsApi(
    [fakeAccount(1), ...closed, fakeAccount(200, "SUSPENDED"), fakeAccount(300)],
    { "/accounts/1": fakeAccount(1), "/accounts/1/balance": fakeAccount(1) },
  );
  renderWithClient(<TransferInputPage />);

  expect(await screen.findByText("110-000300-1")).toBeInTheDocument();
  expect(screen.getAllByText(/^110-\d{6}-1$/)).toHaveLength(1);
});
