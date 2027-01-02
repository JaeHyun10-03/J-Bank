import { screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import HistoryPage from "@/app/history/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { fakeAccount, ok, renderWithClient } from "@/lib/test-support";
import { groupByDay } from "@/lib/transactions";

jest.mock("next/navigation", () => ({ useRouter: () => ({ back: jest.fn() }) }));
jest.mock("../lib/api-client", () => ({ apiClient: { get: jest.fn() } }));
const get = apiClient.get as jest.Mock;

const base = { status: "COMPLETED", type: "TRANSFER", processedAt: "2026-12-24T01:00:00Z" };
const received = {
  ...base,
  transactionId: "3",
  amount: "7000.00",
  direction: "IN",
  counterpartyName: "이서연",
  counterpartyAccountNumber: "110-000002-3",
  balanceAfter: "17000.00",
  memo: "<b>점심</b>",
};
const sent = {
  ...base,
  transactionId: "2",
  amount: "5000.00",
  direction: "OUT",
  counterpartyName: "박지훈",
  balanceAfter: "10000.00",
};
const waiting = { ...sent, transactionId: "1", status: "PENDING_OTP", balanceAfter: null };

function serve(pages: object[][]) {
  get.mockImplementation(async (url: string, config: { params: { page: number } }) => {
    if (url.endsWith("/customers/1/accounts")) {
      return ok({ content: [fakeAccount(5, "SUSPENDED"), fakeAccount(1), fakeAccount(2)] });
    }
    const { page } = config.params;
    return ok({ content: pages[page], page, totalPages: pages.length });
  });
}
const historyCalls = () => get.mock.calls.filter(([url]) => url.endsWith("/transactions"));

beforeEach(() => {
  jest.resetAllMocks();
  useAuthStore.setState({ customerId: "1", name: "김테스트" });
});

it("입금은 +, 출금은 -로 보이고 상대방·잔액·메모가 나온다", async () => {
  serve([[received, sent]]);
  renderWithClient(<HistoryPage />);
  const income = (await screen.findByText("이서연")).closest("li")!;
  expect(within(income).getByText("+7,000원")).toBeTruthy();
  expect(within(income).getByText("잔액 17,000원")).toBeTruthy();
  // 메모의 태그는 실행되지 않고 글자로 보인다.
  expect(within(income).getByText("<b>점심</b>")).toBeTruthy();
  const outgo = screen.getByText("박지훈").closest("li")!;
  expect(within(outgo).getByText("-5,000원")).toBeTruthy();
});

it("상품 가입은 출금과 다른 이름으로, 나간 돈으로 보인다", async () => {
  serve([
    [
      { ...base, transactionId: "5", type: "SUBSCRIPTION", amount: "100000.00", direction: "OUT" },
      { ...base, transactionId: "4", type: "WITHDRAWAL", amount: "3000.00", direction: "OUT" },
    ],
  ]);
  renderWithClient(<HistoryPage />);
  const row = (await screen.findByText("상품 가입")).closest("li")!;
  expect(within(row).getByText("-100,000원")).toBeTruthy();
  expect(screen.getAllByText("출금", { selector: "p" })).toHaveLength(1);
  expect(screen.queryByText(/SUBSCRIPTION/)).toBeNull();
});

it("인증 대기는 완료처럼 보이지 않는다", async () => {
  serve([[waiting]]);
  renderWithClient(<HistoryPage />);
  const row = (await screen.findByText("인증 대기")).closest("li")!;
  expect(within(row).getByText("5,000원")).toBeTruthy();
  expect(within(row).queryByText(/^[+-]/)).toBeNull();
  expect(within(row).queryByText(/잔액/)).toBeNull();
});

it("정상 계좌를 먼저 보이고, 고른 계좌의 내역을 부른다", async () => {
  serve([[]]);
  renderWithClient(<HistoryPage />);
  expect(await screen.findByText("조회된 거래내역이 없습니다.")).toBeTruthy();
  expect(historyCalls()[0][0]).toBe("/accounts/1/transactions");
  await userEvent.selectOptions(screen.getByLabelText("계좌"), "5");
  await waitFor(() => expect(historyCalls().at(-1)[0]).toBe("/accounts/5/transactions"));
});

it("더 보기로 이어 받고, 쪽이 밀려 겹친 거래는 한 번만 보인다", async () => {
  serve([[received, sent], [sent, { ...sent, transactionId: "0", counterpartyName: "최수아" }]]);
  renderWithClient(<HistoryPage />);
  await userEvent.click(await screen.findByRole("button", { name: "더 보기" }));
  expect(await screen.findByText("최수아")).toBeTruthy();
  expect(screen.getAllByText("박지훈")).toHaveLength(1);
  expect(screen.queryByRole("button", { name: "더 보기" })).toBeNull();
});

it("불러오지 못하면 빈 내역이라고 하지 않고 다시 부를 수 있다", async () => {
  serve([[]]);
  const serveOk = get.getMockImplementation()!;
  get.mockImplementation(async (url: string, config) => {
    if (url.endsWith("/transactions")) throw new Error("down");
    return serveOk(url, config);
  });
  renderWithClient(<HistoryPage />);
  expect(await screen.findByText("거래내역을 불러오지 못했습니다.")).toBeTruthy();
  expect(screen.queryByText("조회된 거래내역이 없습니다.")).toBeNull();
  serve([[received]]);
  await userEvent.click(screen.getByRole("button", { name: "다시 불러오기" }));
  expect(await screen.findByText("이서연")).toBeTruthy();
});

it("날짜는 한국 날짜의 처음과 끝으로 묻고, 순서가 뒤집히면 묻지 않는다", async () => {
  serve([[]]);
  renderWithClient(<HistoryPage />);
  await userEvent.type(await screen.findByLabelText("시작일"), "2026-12-24");
  await userEvent.type(screen.getByLabelText("종료일"), "2026-12-24");
  await waitFor(() =>
    expect(historyCalls().at(-1)[1].params).toMatchObject({
      from: "2026-12-24T00:00:00+09:00",
      to: "2026-12-24T23:59:59.999999+09:00",
    }),
  );
  const before = historyCalls().length;
  await userEvent.clear(screen.getByLabelText("종료일"));
  await userEvent.type(screen.getByLabelText("종료일"), "2026-12-23");
  expect(await screen.findByText(/시작일이 종료일보다 늦어요/)).toBeTruthy();
  expect(historyCalls().slice(before).every(([, c]) => c.params.to === undefined)).toBe(true);
});

it("한국 시간으로 날짜를 묶는다", () => {
  const at = (transactionId: string, processedAt: string) => ({ transactionId, processedAt });
  const groups = groupByDay([
    at("3", "2026-12-24T15:00:00Z"),
    at("2", "2026-12-24T14:59:59Z"),
    at("1", "2026-12-23T15:00:00Z"),
  ]);
  expect(groups.map((g) => g.items.map((t) => t.transactionId))).toEqual([["3"], ["2", "1"]]);
});
