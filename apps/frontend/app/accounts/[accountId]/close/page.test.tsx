import "@testing-library/jest-dom";
import { screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, renderWithClient } from "@/lib/test-support";
import AccountClosePage from "./page";

jest.mock("next/navigation", () => ({
  useParams: () => ({ accountId: "1" }),
  useRouter: () => ({ push: jest.fn(), back: jest.fn(), replace: jest.fn() }),
}));

const HOME_KEY = ["accounts", "1", "ACTIVE,SUSPENDED,DORMANT"];

beforeEach(() => useAuthStore.setState({ customerId: "1", name: "김테스트" }));
afterEach(() => jest.restoreAllMocks());

async function closeAccount() {
  await userEvent.click(screen.getByRole("button", { name: "계좌해지" }));
  await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));
}

describe("해지 후 계좌 목록 캐시", () => {
  it("해지에 성공하면 옛 목록을 버려 홈이 해지 계좌를 잠깐이라도 그리지 않는다", async () => {
    jest.spyOn(apiClient, "delete").mockResolvedValue({ data: {} });
    const { client } = renderWithClient(<AccountClosePage />);
    client.setQueryData(HOME_KEY, [fakeAccount(1)]);
    await closeAccount();

    expect(await screen.findByText("계좌해지 완료")).toBeInTheDocument();
    expect(client.getQueryData(HOME_KEY)).toBeUndefined();
  });

  it("해지가 거절되면 목록을 그대로 둔다", async () => {
    jest.spyOn(apiClient, "delete").mockRejectedValue(new Error("rejected"));
    const { client } = renderWithClient(<AccountClosePage />);
    client.setQueryData(HOME_KEY, [fakeAccount(1)]);
    await closeAccount();

    expect(client.getQueryData(HOME_KEY)).toHaveLength(1);
  });
});
