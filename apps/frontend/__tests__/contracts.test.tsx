import { cleanup, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import ContractsPage from "@/app/contracts/page";
import ReceivePage from "@/app/contracts/[contractNumber]/receive/page";
import TerminatePage from "@/app/contracts/[contractNumber]/terminate/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { clearUnresolved } from "@/lib/money-request";
import {
  apiError,
  fakeAccount,
  lateResponse,
  networkError,
  ok,
  renderWithClient,
} from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({ contractNumber: "7" }),
}));
jest.mock("../lib/api-client", () => ({ apiClient: { get: jest.fn(), post: jest.fn() } }));
const get = apiClient.get as jest.Mock;
const post = apiClient.post as jest.Mock;

const active = {
  contractNumber: "7",
  productCode: "j-farm",
  productName: "J팜 농장",
  status: "ACTIVE",
  subscriptionAmount: "1000000.00",
  subscribedAt: "2026-01-02T06:00:00Z",
  maturityAt: "2027-01-02T06:00:00Z",
  interestRate: "0.0300",
  accountNumber: "110-000001-1",
  accountStatus: "ACTIVE",
  receivableAmount: "1025380.00",
  payoutIssue: null,
  payout: null,
};
const payout = {
  contractNumber: "7",
  payoutType: "EARLY_TERMINATION",
  principal: "1000000.00",
  appliedRate: "0.018000",
  heldDays: 200,
  grossInterest: "9863.00",
  incomeTax: "1380.00",
  localIncomeTax: "130.00",
  totalAmount: "1008353.00",
  accountNumber: "110-000001-1",
  paidAt: "2026-07-21T01:00:00Z",
};
const principalOnly = {
  ...payout,
  payoutType: "UNPAID",
  appliedRate: null,
  heldDays: null,
  grossInterest: null,
  incomeTax: null,
  localIncomeTax: null,
  totalAmount: "1000000.00",
};
const unpaid = {
  ...active,
  status: "MATURED",
  interestRate: null,
  receivableAmount: "1000000.00",
  payoutIssue: "UNPAID",
};
const quote = {
  ...payout,
  totalAmount: "1008353.00",
  maturityTotalAmount: "1025380.00",
};

/** 값이 Error면 그 요청은 실패한다. */
function serve({
  contracts = [] as object[],
  totalPages = 1,
  unpaidContracts = [] as object[] | Error,
  quotes = [quote] as (object | Error)[],
  accounts = [fakeAccount(1), fakeAccount(2)],
} = {}) {
  const answer = (value: unknown) => {
    if (value instanceof Error) throw value;
    return ok(value);
  };
  let asked = 0;
  get.mockImplementation(async (url: string) => {
    if (url.endsWith("/contracts/unpaid")) return answer(unpaidContracts);
    if (url.endsWith("/contracts")) return answer({ content: contracts, page: 0, totalPages });
    if (url.endsWith("/termination")) {
      return answer(quotes[Math.min(asked++, quotes.length - 1)]);
    }
    return answer({ content: accounts });
  });
}

const keyOf = (call: number) => post.mock.calls[call][2].headers["Idempotency-Key"];

beforeEach(() => {
  jest.resetAllMocks();
  clearUnresolved();
  useAuthStore.setState({ customerId: "1", name: "김테스트" });
});

describe("내 가입상품", () => {
  /** "이름: 값"으로 읽은 계약 하나의 줄. 날짜는 뺀다. */
  async function rowsOf(contract: object) {
    serve({ contracts: [contract] });
    renderWithClient(<ContractsPage />);
    const heading = await screen.findByRole("heading", { name: "J팜 농장" });
    return Array.from(heading.closest("section")!.querySelectorAll("dl > div"))
      .map((r) => `${r.querySelector("dt")?.textContent}: ${r.querySelector("dd")?.textContent}`)
      .filter((row) => !/^(계약번호|가입일|만기일|받은 날)/.test(row));
  }

  it("가입 중이면 금리와 만기에 받을 세후 금액, 중도해지 버튼을 보인다", async () => {
    expect(await rowsOf(active)).toEqual([
      "가입금액: 1,000,000원",
      "가입 금리: 연 3.00%",
      "만기에 받을 금액(세후): 1,025,380원",
    ]);
    expect(screen.getByRole("link", { name: "중도해지" }).getAttribute("href")).toBe(
      "/contracts/7/terminate",
    );
  });

  it("끝난 계약은 지급 기록을 보이고 중도해지 버튼이 없다", async () => {
    const ended = { ...active, status: "TERMINATED", receivableAmount: null, payout };
    expect(await rowsOf(ended)).toEqual([
      "가입금액: 1,000,000원",
      "가입 금리: 연 3.00%",
      "적용 금리: 연 1.80%",
      "이자(세전): 9,863원",
      "세금: 1,510원",
      "받은 금액: 1,008,353원",
      "받은 계좌: 110-000001-1",
    ]);
    expect(screen.queryByRole("link", { name: "중도해지" })).toBeNull();
  });

  it("기록이 없는 예전 계약은 금리와 받은 금액을 지어내지 않는다", async () => {
    const old = { ...active, status: "MATURED", interestRate: null, receivableAmount: null };
    expect(await rowsOf(old)).toEqual(["가입금액: 1,000,000원"]);
  });

  it("원금만 받은 계약은 이자를 0원으로 적지 않는다", async () => {
    const received = { ...unpaid, receivableAmount: null, payoutIssue: null, payout: principalOnly };
    expect(await rowsOf(received)).toEqual([
      "가입금액: 1,000,000원",
      "지급 내용: 원금만 지급",
      "받은 금액: 1,000,000원",
      "받은 계좌: 110-000001-1",
    ]);
  });

  it("지급을 보류한 계약은 금액과 버튼 없이 문의를 안내한다", async () => {
    const held = { ...active, receivableAmount: null, payoutIssue: "ON_HOLD" };
    expect(await rowsOf(held)).toEqual(["가입금액: 1,000,000원", "가입 금리: 연 3.00%"]);
    expect(screen.getByText(/고객센터에 문의해주세요/)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "중도해지" })).toBeNull();
    expect(screen.queryByText(/받지 못한 돈/)).toBeNull();
  });

  it("가입 계좌가 해지된 만기 전 계약은 만기일부터 다른 계좌로 받을 수 있다고 안내한다", async () => {
    await rowsOf({ ...active, accountStatus: "CLOSED" });
    expect(screen.getByText(/만기일부터 이 화면에서 다른 내 계좌로/)).toBeTruthy();
    expect(screen.queryByRole("link", { name: "중도해지" })).toBeNull();
  });

  it("받지 못한 돈이 목록의 뒤쪽 계약이어도 처음 화면의 맨 위에서 알린다", async () => {
    const first = Array.from({ length: 20 }, (_, i) => ({
      ...active,
      contractNumber: String(100 + i),
    }));
    serve({ contracts: first, totalPages: 2, unpaidContracts: [unpaid] });
    renderWithClient(<ContractsPage />);

    const notice = await screen.findByRole("region", { name: "받지 못한 돈" });
    expect(notice.textContent).toContain("1,000,000원");
    expect(
      within(notice).getByRole("link", { name: "받을 계좌 고르기" }).getAttribute("href"),
    ).toBe("/contracts/7/receive");
    await waitFor(() => expect(screen.getAllByText("가입 중")).toHaveLength(20));
    expect(screen.getByRole("button", { name: "더 보기" })).toBeTruthy();
  });

  it("받지 못한 돈을 확인하지 못하면 없는 것처럼 보이지 않는다", async () => {
    serve({ contracts: [active], unpaidContracts: new Error("down") });
    renderWithClient(<ContractsPage />);
    expect(await screen.findByText(/받지 못한 돈이 있는지 확인하지 못했습니다/)).toBeTruthy();
    expect(screen.getByRole("heading", { name: "J팜 농장" })).toBeTruthy();
  });

  it("가입상품을 불러오지 못하면 없다고 하지 않는다", async () => {
    get.mockRejectedValue(new Error("down"));
    renderWithClient(<ContractsPage />);
    expect(await screen.findByText("가입상품을 불러오지 못했습니다.")).toBeTruthy();
    expect(screen.queryByText("가입한 상품이 없어요")).toBeNull();
  });
});

describe("중도해지", () => {
  async function confirm() {
    await userEvent.click(await screen.findByRole("button", { name: "중도해지하기" }));
    await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));
  }

  it("지금 받을 금액과 만기에 받을 금액을 나란히 보이고 한 번 더 확인해야 보낸다", async () => {
    serve();
    const { client } = renderWithClient(<TerminatePage />);
    const refresh = jest.spyOn(client, "invalidateQueries");

    expect((await screen.findByText("지금 해지하면")).parentElement?.textContent).toContain(
      "1,008,353원",
    );
    expect(screen.getByText("만기까지 두면").parentElement?.textContent).toContain("1,025,380원");
    expect(screen.getByText(/17,027원 덜 받아요/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "중도해지하기" }));
    expect(post).not.toHaveBeenCalled();

    post.mockResolvedValueOnce(ok(payout));
    await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));

    expect(await screen.findByText("중도해지가 끝났어요")).toBeTruthy();
    expect(post.mock.calls[0].slice(0, 2)).toEqual([
      "/contracts/7/termination",
      { expectedTotalAmount: "1008353.00" },
    ]);
    const refreshed = refresh.mock.calls.map(([filter]) => filter?.queryKey?.[0]);
    expect(refreshed).toEqual(
      expect.arrayContaining(["account-balance", "transactions", "accounts", "contracts"]),
    );
  });

  it("응답을 기다리는 동안 버튼이 막혀 한 번만 보낸다", async () => {
    serve();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    renderWithClient(<TerminatePage />);
    await userEvent.click(await screen.findByRole("button", { name: "중도해지하기" }));
    await userEvent.dblClick(screen.getByRole("button", { name: "해지할게요" }));

    const waiting = (await screen.findByRole("button", { name: "처리 중..." })) as HTMLButtonElement;
    expect(waiting.disabled).toBe(true);
    expect(post).toHaveBeenCalledTimes(1);
    late.answer(ok(payout));
    expect(await screen.findByText("중도해지가 끝났어요")).toBeTruthy();
  });

  it("금액이 바뀌었으면 해지하지 않고 새 금액을 보인 뒤 다시 확인받는다", async () => {
    serve({ quotes: [quote, { ...quote, totalAmount: "1008400.00" }] });
    post.mockRejectedValueOnce(apiError(409, "PRD_006_PAYOUT_AMOUNT_CHANGED"));
    renderWithClient(<TerminatePage />);
    await confirm();

    expect(await screen.findByText("1,008,400원")).toBeTruthy();
    expect(screen.getByText(/새 금액을 확인하고/)).toBeTruthy();
    expect(screen.queryByText("중도해지가 끝났어요")).toBeNull();

    post.mockResolvedValueOnce(ok(payout));
    await confirm();
    await screen.findByText("중도해지가 끝났어요");
    expect(post.mock.calls[1][1]).toEqual({ expectedTotalAmount: "1008400.00" });
    expect(keyOf(1)).not.toBe(keyOf(0));
  });

  it("결과를 모르면 실패라고 하지 않고 같은 키로 이어 간다", async () => {
    serve();
    post.mockRejectedValueOnce(networkError());
    renderWithClient(<TerminatePage />);
    await confirm();
    expect(await screen.findByText(/처리 결과를 확인하지 못했습니다/)).toBeTruthy();

    post.mockResolvedValueOnce(ok(payout));
    await confirm();
    expect(await screen.findByText("중도해지가 끝났어요")).toBeTruthy();
    expect(screen.getByText(/한 번만 처리했어요/)).toBeTruthy();
    expect(keyOf(1)).toBe(keyOf(0));
  });

  it.each([
    ["ACC_009_ACCOUNT_STATUS_INVALID", /가입 계좌가 정지·휴면·해지 상태/],
    ["PRD_003_CONTRACT_ENDED", /이미 끝난 계약입니다/],
    ["PRD_004_CONTRACT_MATURED", /만기일이 된 계약/],
    ["PRD_005_PAYOUT_ON_HOLD", /고객센터에 문의/],
  ])("해지할 수 없으면(%s) 금액과 버튼 없이 이유를 보인다", async (code, reason) => {
    serve({ quotes: [apiError(409, code)] });
    renderWithClient(<TerminatePage />);
    expect(await screen.findByText(reason)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "중도해지하기" })).toBeNull();
  });
});

describe("받지 못한 돈 받기", () => {
  const choose = async (accountNumber: string) => {
    await userEvent.click(await screen.findByRole("button", { name: new RegExp(accountNumber) }));
    await userEvent.click(screen.getByRole("button", { name: "받을게요" }));
  };

  it("고른 계좌로 받고 결과를 보인다", async () => {
    serve({ unpaidContracts: [unpaid] });
    post.mockResolvedValueOnce(ok({ ...principalOnly, accountNumber: "110-000002-1" }));
    renderWithClient(<ReceivePage />);
    expect(await screen.findByText(/1,000,000원을 받아요/)).toBeTruthy();
    await choose("110-000002-1");

    expect(await screen.findByText("받지 못한 돈을 넣어드렸어요")).toBeTruthy();
    expect(screen.getByText("110-000002-1")).toBeTruthy();
    expect(screen.queryByText(/이자/)).toBeNull();
    expect(post.mock.calls[0].slice(0, 2)).toEqual([
      "/contracts/7/unpaid-payout",
      { accountNumber: "110-000002-1" },
    ]);
  });

  it("결과를 모르면 다시 들어와 같은 계좌를 골라도 같은 키를 쓴다", async () => {
    serve({ unpaidContracts: [unpaid] });
    post.mockRejectedValueOnce(networkError());
    renderWithClient(<ReceivePage />);
    await choose("110-000002-1");
    expect(await screen.findByText(/처리 결과를 확인하지 못했습니다/)).toBeTruthy();
    cleanup();

    post.mockResolvedValueOnce(ok(principalOnly));
    renderWithClient(<ReceivePage />);
    await choose("110-000002-1");
    await screen.findByText("받지 못한 돈을 넣어드렸어요");
    expect(keyOf(1)).toBe(keyOf(0));
  });

  it("받을 돈이 없거나 받을 계좌가 없으면 그렇게 알린다", async () => {
    serve();
    renderWithClient(<ReceivePage />);
    expect(await screen.findByText("이 상품에는 받지 못한 돈이 없어요.")).toBeTruthy();
    cleanup();

    serve({ unpaidContracts: [unpaid], accounts: [] });
    renderWithClient(<ReceivePage />);
    expect(await screen.findByText("받을 수 있는 계좌가 없습니다.")).toBeTruthy();
  });
});
