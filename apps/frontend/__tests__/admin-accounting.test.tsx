import {
  AUDIT_EVENT,
  AUDIT_TARGET,
  auditDetail,
  CLOSING_MISMATCH,
  GL_ACCOUNT,
  label,
  TRANSACTION_TYPE,
} from "@/lib/admin/labels";
import { act, screen, within } from "@testing-library/react";
import { QueryClientProvider } from "@tanstack/react-query";
import userEvent from "@testing-library/user-event";
import AdminAccountingPage from "@/app/admin/(console)/accounting/page";
import AdminDailyClosingPage from "@/app/admin/(console)/accounting/[closingId]/page";
import AdminAccountEntriesPage from "@/app/admin/(console)/accounting/[closingId]/accounts/[account]/page";
import AdminReconciliationPage from "@/app/admin/(console)/batch/reconciliations/[reconciliationId]/page";
import AdminSummaryPage from "@/app/admin/(console)/page";
import { adminClient } from "@/lib/admin/client";
import { apiError, lateResponse, ok, renderWithClient } from "@/lib/test-support";

let params: Record<string, string> = {};
jest.mock("next/navigation", () => ({
  useRouter: () => ({ push: jest.fn(), replace: jest.fn() }),
  usePathname: () => "/admin/accounting",
  useParams: () => params,
  useSearchParams: () => new URLSearchParams(),
}));

const get = jest.spyOn(adminClient, "get");

beforeEach(() => {
  jest.resetAllMocks();
  params = { closingId: "2", account: "CASH", reconciliationId: "7" };
});

const closed = {
  closingId: "2",
  type: "DAILY",
  date: "2027-01-01",
  status: "CLOSED",
  periodStart: "2026-12-31T15:00:00Z",
  periodEnd: "2027-01-01T15:00:00Z",
  blockedReason: null,
  mismatchCount: 0,
  lateEntryCount: 0,
  finishedAt: "2027-01-02T00:05:00Z",
};
const blocked = {
  ...closed,
  status: "BLOCKED",
  blockedReason: "MISMATCHED_ENTRIES",
  mismatchCount: 101,
};
const opening = {
  ...closed,
  closingId: "1",
  type: "OPENING",
  periodStart: null,
  periodEnd: "2027-01-01T05:00:00Z",
};
const balances = [
  {
    account: "CASH",
    increasesOn: "DEBIT",
    openingBalance: "1000.00",
    debitTotal: "300.00",
    creditTotal: "50.00",
    closingBalance: "1250.00",
  },
  {
    account: "DEMAND_DEPOSIT",
    increasesOn: "CREDIT",
    openingBalance: "1000.00",
    debitTotal: "50.00",
    creditTotal: "300.00",
    closingBalance: "1250.00",
  },
];
const detail = (closing: object, more = {}) =>
  ok({ closing, balances, mismatches: [], lateEntries: [], ...more });
const rowsOf = (name: string) =>
  within(screen.getByRole("table", { name })).getAllByRole("row").slice(1);

describe("일마감 목록", () => {
  it("같은 날의 기초잔액과 마감을 구분하고 각자의 번호로 잇는다", async () => {
    get.mockResolvedValue(ok({ content: [blocked, opening] }) as never);
    renderWithClient(<AdminAccountingPage />);
    expect(screen.getByRole("status").textContent).toBe("불러오는 중이에요");
    await screen.findByRole("table");
    const [first, second] = rowsOf("일마감");
    expect(within(first).getByRole("link", { name: "2027-01-01" }).getAttribute("href")).toBe(
      "/admin/accounting/2",
    );
    expect(first.textContent).toMatch(/막힘.*101건/);
    expect(
      within(second).getByRole("link", { name: "기초잔액 (2027-01-01 14:00:00)" }).getAttribute("href"),
    ).toBe("/admin/accounting/1");
  });

  it("빈 목록과 실패를 구분하고 다시 부를 수 있다", async () => {
    get.mockRejectedValueOnce(apiError(500, "COMMON_999")).mockResolvedValueOnce(
      ok({ content: [] }) as never,
    );
    renderWithClient(<AdminAccountingPage />);
    await userEvent.click(await screen.findByRole("button", { name: "다시 불러오기" }));
    await screen.findByText("아직 마감한 기록이 없어요.");
    expect(screen.queryByRole("button", { name: "다시 불러오기" })).toBeNull();
  });
});

describe("일계표", () => {
  it("계정마다 금액을 보이고 내역으로 잇는다", async () => {
    get.mockResolvedValue(detail(closed) as never);
    renderWithClient(<AdminDailyClosingPage />);
    await screen.findByRole("heading", { name: "일계표 2027-01-01" });
    expect(get.mock.calls[0][0]).toBe("/admin/daily-closings/2");
    const [cash] = rowsOf("계정별 금액");
    expect(within(cash).getByRole("link", { name: "현금" }).getAttribute("href")).toBe(
      "/admin/accounting/2/accounts/CASH",
    );
    expect(cash.textContent).toMatch(/차변.*1,000원.*300원.*50원.*1,250원/);
    expect(screen.getByText("차변 합계").nextSibling?.textContent).toBe("350원");
    expect(screen.getByText("대변 합계").nextSibling?.textContent).toBe("350원");
    expect(screen.queryByRole("alert")).toBeNull();
    expect(screen.queryByText("늦게 들어온 기록", { selector: "h2" })).toBeNull();
  });

  it("막힌 날은 이유와 어긋난 거래, 다 보이지 않은 건수를 알린다", async () => {
    get.mockResolvedValue(
      detail(blocked, {
        mismatches: [
          { transactionId: "77", transactionType: "DEPOSIT", amount: "300.00", reason: "MISSING_BANK_ENTRY" },
        ],
      }) as never,
    );
    renderWithClient(<AdminDailyClosingPage />);
    expect((await screen.findByRole("alert")).textContent).toContain("맞지 않는 거래가 있어");
    expect(rowsOf("어긋난 거래")[0].textContent).toMatch(/77.*입금.*300원.*은행 쪽 기록이 없음/);
    expect(screen.getByText(/100건이 더 있어요/)).toBeTruthy();
    expect(screen.getByText(/확정하지 못한 값이에요/)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "현금" })).toBeNull();
  });

  // 어긋난 거래가 0건이어도 이유 없이 막혔다고 보이면 안 된다.
  it.each([
    ["UNBALANCED", /모든 계정의 차변과 대변의 합이 달라/],
    ["CLOSED_PERIOD_CHANGED", /이미 마감한 날의 기록이 바뀌었거나/],
  ])("어긋난 거래가 없는 막힘(%s)도 이유를 보인다", async (blockedReason, message) => {
    get.mockResolvedValue(
      detail({ ...blocked, blockedReason, mismatchCount: 0 }, { balances: [] }) as never,
    );
    renderWithClient(<AdminDailyClosingPage />);
    expect((await screen.findByRole("alert")).textContent).toMatch(message);
    expect(screen.queryByText(/어긋난 거래/)).toBeNull();
    expect(screen.getByText("더한 금액이 없어요.")).toBeTruthy();
  });

  it("늦게 들어온 기록과 다 보이지 않은 건수를 알린다", async () => {
    get.mockResolvedValue(
      detail(
        { ...closed, lateEntryCount: 102 },
        {
          lateEntries: [
            { account: "CASH", transactionId: "9", entryType: "DEBIT", amount: "5.00", occurredAt: "2026-12-31T14:59:59Z" },
          ],
        },
      ) as never,
    );
    renderWithClient(<AdminDailyClosingPage />);
    await screen.findByText(/앞 마감을 바꾸지 않고/);
    expect(rowsOf("늦게 들어온 기록")[0].textContent).toMatch(/2026-12-31 23:59:59.*9.*현금.*차변.*5원/);
    expect(screen.getByText(/101건이 더 있어요/)).toBeTruthy();
  });

  it("막힌 날에는 늦게 들어온 기록의 목록이 언제 나오는지 알린다", async () => {
    get.mockResolvedValue(detail({ ...blocked, lateEntryCount: 3 }) as never);
    renderWithClient(<AdminDailyClosingPage />);
    expect(await screen.findByText("3건. 목록은 마감된 뒤에 나와요")).toBeTruthy();
  });

  it("기초잔액은 잔액만 보이고 내역으로 잇지 않는다", async () => {
    params.closingId = "1";
    get.mockResolvedValue(detail(opening) as never);
    renderWithClient(<AdminDailyClosingPage />);
    await screen.findByText("회계 기록을 시작한 시각의 계정별 잔액이에요.");
    expect(screen.queryByText("앞 잔액")).toBeNull();
    expect(screen.queryByRole("link")).toBeNull();
  });

  it("없는 번호로 들어오면 빈 일계표로 보이지 않는다", async () => {
    get.mockRejectedValue(apiError(404, "COMMON_004_NOT_FOUND"));
    renderWithClient(<AdminDailyClosingPage />);
    await screen.findByRole("button", { name: "다시 불러오기" });
    expect(screen.queryByText("계정별 금액")).toBeNull();
  });

  it("늦게 온 앞 화면의 응답이 지금 날짜를 덮지 않는다", async () => {
    const late = lateResponse();
    get
      .mockReturnValueOnce(late.promise as never)
      .mockResolvedValueOnce(detail({ ...closed, closingId: "3", date: "2027-01-02" }) as never);
    const { client, rerender } = renderWithClient(<AdminDailyClosingPage />);
    params = { ...params, closingId: "3" };
    rerender(
      <QueryClientProvider client={client}>
        <AdminDailyClosingPage />
      </QueryClientProvider>,
    );
    await screen.findByRole("heading", { name: "일계표 2027-01-02" });
    await act(async () => late.answer(detail(closed)));
    expect(screen.getByRole("heading", { name: "일계표 2027-01-02" })).toBeTruthy();
  });
});

describe("계정 내역", () => {
  const entry = (entryId: string, more = {}) => ({
    entryId,
    occurredAt: "2027-01-01T01:00:00Z",
    transactionId: `t${entryId}`,
    transactionType: "DEPOSIT",
    entryType: "DEBIT",
    amount: "300.00",
    late: false,
    ...more,
  });

  it("이어 받으면 앞의 줄을 남기고 받은 위치를 보낸다", async () => {
    get
      .mockResolvedValueOnce(detail(closed) as never)
      .mockResolvedValueOnce(ok({ content: [entry("5")], nextCursor: "c1" }) as never)
      .mockResolvedValueOnce(ok({ content: [entry("4", { late: true })], nextCursor: null }) as never);
    renderWithClient(<AdminAccountEntriesPage />);
    await userEvent.click(await screen.findByRole("button", { name: "더 보기" }));
    await screen.findByText("t4");
    expect(screen.getByRole("heading", { name: "현금 내역" })).toBeTruthy();
    const [first, second] = rowsOf("계정 내역");
    expect(first.textContent).toMatch(/2027-01-01 10:00:00.*t5.*입금.*차변.*300원/);
    expect(first.textContent).not.toContain("늦게 들어옴");
    expect(second.textContent).toContain("늦게 들어옴");
    expect(get.mock.calls[2]).toEqual([
      "/admin/daily-closings/2/accounts/CASH/entries",
      { params: { cursor: "c1" } },
    ]);
    expect(screen.queryByRole("button", { name: "더 보기" })).toBeNull();
    expect(screen.getByRole("link", { name: /돌아가기/ }).getAttribute("href")).toBe("/admin/accounting/2");
  });

  it.each([
    [closed, "이 날 이 계정에는 거래가 없어요."],
    [blocked, "마감이 막힌 날이라 들어갈 거래가 아직 정해지지 않았어요."],
    [opening, "기초잔액은 합계만 있고 거래별 내역이 없어요."],
  ])("비어 있는 이유를 구분한다", async (closing, message) => {
    get.mockResolvedValueOnce(detail(closing) as never).mockResolvedValueOnce(ok({ content: [] }) as never);
    renderWithClient(<AdminAccountEntriesPage />);
    await screen.findByText(message);
  });

  it("내역을 받지 못하면 거래가 없다고 보이지 않는다", async () => {
    get
      .mockResolvedValueOnce(detail(closed) as never)
      .mockRejectedValueOnce(apiError(500, "COMMON_999"));
    renderWithClient(<AdminAccountEntriesPage />);
    await screen.findByRole("button", { name: "다시 불러오기" });
    expect(screen.queryByText(/거래가 없어요/)).toBeNull();
  });
});

describe("요약의 일마감", () => {
  const summary = (dailyClosing: string) =>
    get.mockResolvedValue(ok({ failedBatchJobs: 0, reconciliation: "OK", dailyClosing }) as never);

  it.each([
    ["BLOCKED", "막힘", "맞지 않는 거래가 있어 일마감이 막혔어요."],
    ["BEHIND", "밀림", "어제까지 중 마감하지 않은 날이 있어요."],
  ])("%s이면 경고하고 일마감으로 잇는다", async (state, tile, message) => {
    summary(state);
    renderWithClient(<AdminSummaryPage />);
    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toContain(message);
    expect(
      within(alert).getByRole("link", { name: "일마감에서 확인하기" }).getAttribute("href"),
    ).toBe("/admin/accounting");
    expect(screen.getByText(tile)).toBeTruthy();
  });

  it("정상이면 경고하지 않는다", async () => {
    summary("OK");
    renderWithClient(<AdminSummaryPage />);
    expect((await screen.findByRole("link", { name: /일마감/ })).textContent).toBe("일마감정상");
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("원장 대사의 은행 쪽 검사", () => {
  const result = { problem: true, checkedAccounts: 2, mismatchedAccounts: 0, transferBalanced: true };

  it("항목마다 두 값과 차이를 보인다", async () => {
    get.mockResolvedValue(
      ok({
        result,
        mismatches: [],
        generalLedger: {
          debitTotal: "500.00",
          creditTotal: "500.00",
          balanced: true,
          timeDepositBalance: "300.00",
          activeContractTotal: "200.00",
          timeDepositMatched: false,
          closedDepositBalance: "70.00",
          closedLedgerTotal: "70.00",
          closedDepositMatched: true,
          pendingLateEntryCount: 2,
        },
      }) as never,
    );
    renderWithClient(<AdminReconciliationPage />);
    await screen.findByRole("table", { name: "은행 쪽 기록과 마감" });
    const rows = rowsOf("은행 쪽 기록과 마감");
    expect(rows[0].textContent).toMatch(/500원.*500원.*0원.*일치$/);
    expect(rows[1].textContent).toMatch(/정기예금.*300원.*200원.*100원.*불일치$/);
    expect(rows[2].textContent).toMatch(/70원.*70원.*0원.*일치$/);
    expect(screen.getByText(/기록 2건은 다음 마감에 들어가므로/)).toBeTruthy();
  });

  it("검사하지 않던 때의 결과를 정상으로 보이지 않는다", async () => {
    get.mockResolvedValue(ok({ result, mismatches: [], generalLedger: null }) as never);
    renderWithClient(<AdminReconciliationPage />);
    await screen.findByText(/은행 쪽 기록을 검사하지 않았어요/);
    expect(screen.queryByRole("table", { name: "은행 쪽 기록과 마감" })).toBeNull();
  });
});

it("예금 작업으로 늘어난 계정·거래·마감 이유·감사 사건의 이름이 한글로 나온다", () => {
  expect(label(GL_ACCOUNT, "WITHHOLDING_TAX")).toBe("세금 예수금");
  expect(label(TRANSACTION_TYPE, "TERMINATED_PRINCIPAL")).toBe("중도해지 원금");
  expect(label(TRANSACTION_TYPE, "UNPAID_PRINCIPAL")).toBe("미지급 원금");
  expect(label(CLOSING_MISMATCH, "DIFFERENT_WITHHOLDING_TAX")).toContain("세금");
  expect(label(AUDIT_EVENT, "CONTRACT_TERMINATED")).toBe("중도해지");
  expect(label(AUDIT_EVENT, "UNPAID_AMOUNT_PAID")).toBe("미지급금 지급");
  expect(label(AUDIT_TARGET, "PRODUCT_CONTRACT")).toBe("상품 계약");
  expect(auditDetail("CONTRACT_TERMINATED", "principal", "1000.00")[0]).toBe("원금");
});
