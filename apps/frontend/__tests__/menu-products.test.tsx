import { cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import ContractsPage from "@/app/contracts/page";
import LoginIdPage from "@/app/login/id/page";
import MenuPage from "@/app/menu/page";
import ProductDetailPage from "@/app/products/[productCode]/page";
import ProductListPage from "@/app/products/page";
import SubscribePage from "@/app/products/[productCode]/subscribe/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { clearUnresolved } from "@/lib/money-request";
import { apiError, fakeAccount, networkError, ok, renderWithClient } from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
let productCode = "j-farm";
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({ productCode }),
}));
jest.mock("../lib/api-client", () => ({ apiClient: { get: jest.fn(), post: jest.fn() } }));
const get = apiClient.get as jest.Mock;
const post = apiClient.post as jest.Mock;

const products = [
  {
    productCode: "j-farm",
    productName: "J팜 농장",
    interestRate: "0.0300",
    minSubscriptionAmount: "10000.00",
    contractPeriodMonths: 12,
  },
];

function serve({ accounts = [fakeAccount(1, "ACTIVE", "50000.00")], contracts = [] as object[] } = {}) {
  get.mockImplementation(async (url: string) => {
    if (url === "/products") return ok({ content: products });
    if (url.endsWith("/contracts")) return ok({ content: contracts, page: 0, totalPages: 1 });
    return ok({ content: accounts });
  });
}

beforeEach(() => {
  jest.resetAllMocks();
  clearUnresolved();
  productCode = "j-farm";
  useAuthStore.setState({ customerId: "1", name: "김테스트" });
});

describe("전체 메뉴", () => {
  it("탭은 홈·상품·내역·전체이고 메뉴는 모두 실제 화면으로 이어진다", async () => {
    serve();
    renderWithClient(<MenuPage />);
    await screen.findByRole("link", { name: "이체하기" });
    const links = screen
      .getAllByRole("link")
      .map((a) => `${a.textContent} ${a.getAttribute("href")}`);
    expect(links).toEqual([
      "이체하기 /accounts/1/transfer",
      "가져오기 /accounts/1/pull",
      "예약·자동이체 /scheduled-transfers",
      "거래내역 /history",
      "계좌 개설 /accounts/open",
      "예적금 상품 /products",
      "내 가입상품 /contracts",
      "홈 /",
      "상품 /products",
      "내역 /history",
      "전체 /menu",
      // 넓은 화면의 여백에만 보이는 안내. 보이는 너비는 e2e에서 확인한다.
      "어드민 둘러보기(새 탭) /admin/login",
    ]);
  });

  it("거래할 계좌가 없으면 이체와 가져오기를 보이지 않는다", async () => {
    serve({ accounts: [] });
    renderWithClient(<MenuPage />);
    await waitFor(() => expect(get).toHaveBeenCalled());
    expect(screen.queryByText("이체하기")).toBeNull();
    expect(screen.getByRole("link", { name: "계좌 개설" })).toBeTruthy();
  });
});

describe("상품", () => {
  it("서버가 파는 상품만 이름·금리·조건과 함께 보인다", async () => {
    serve();
    renderWithClient(<ProductListPage />);
    const link = await screen.findByRole("link", { name: /J팜 농장/ });
    expect(link.textContent).toContain("12개월 · 10,000원부터");
    expect(link.textContent).toContain("연 3.00%");
    expect(screen.queryByText(/대출|카드/)).toBeNull();
  });

  it("팔지 않는 상품 주소로 들어오면 목록으로 보낸다", async () => {
    serve();
    productCode = "credit-loan";
    renderWithClient(<ProductDetailPage />);
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/products"));
  });

  it("목록을 불러오지 못했을 때는 없는 상품으로 보지 않는다", async () => {
    get.mockRejectedValue(new Error("down"));
    renderWithClient(<ProductDetailPage />);
    expect(await screen.findByText("상품을 불러오지 못했습니다.")).toBeTruthy();
    expect(router.replace).not.toHaveBeenCalled();
  });

  async function enter(digits: string) {
    renderWithClient(<SubscribePage />);
    await screen.findByText(/J팜 농장/);
    await userEvent.click(await screen.findByRole("button", { name: /110-000001-1/ }));
    for (const digit of digits) await userEvent.click(screen.getByRole("button", { name: digit }));
    return screen.getByRole("button", { name: "가입하기" }) as HTMLButtonElement;
  }

  it.each([
    ["9999", true],
    ["10000", false],
    ["50000", false],
    ["50001", true],
  ])("%s원이면 가입 버튼 막힘은 %s", async (digits, blocked) => {
    serve();
    expect((await enter(digits)).disabled).toBe(blocked);
  });

  const keyOf = (call: number) => post.mock.calls[call][2].headers["Idempotency-Key"];

  it("응답이 끊기면 같은 키로 이어 가고 한 번만 처리했다고 알린다", async () => {
    serve();
    const button = await enter("10000");
    post.mockRejectedValueOnce(networkError());
    await userEvent.click(button);
    expect(await screen.findByText(/다시 눌러도 같은 거래는 한 번만 처리됩니다/)).toBeTruthy();
    expect(screen.queryByText(/완료됐어요/)).toBeNull();

    post.mockResolvedValueOnce(ok({ contractNumber: "7", maturityAt: "2027-01-02T00:00:00Z" }));
    await userEvent.click(button);
    expect(await screen.findByText(/가입이 완료됐어요/)).toBeTruthy();
    expect(screen.getByText(/한 번만 처리했어요/)).toBeTruthy();
    expect(keyOf(0)).toBeTruthy();
    expect(keyOf(1)).toBe(keyOf(0));
    expect(post.mock.calls[1][1]).toEqual(post.mock.calls[0][1]);
  });

  it("결과를 모른 채 나갔다가 같은 내용으로 돌아오면 먼저 알리고 같은 키를 쓴다", async () => {
    serve();
    post.mockRejectedValueOnce(networkError());
    const first = await enter("20000");
    await userEvent.click(first);
    await screen.findByText(/다시 눌러도/);
    cleanup();

    const button = await enter("20000");
    expect(screen.getByText(/두 번 처리하지 않아요/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ contractNumber: "8" }));
    await userEvent.click(button);
    await screen.findByText(/가입이 완료됐어요/);
    expect(keyOf(1)).toBe(keyOf(0));
  });

  it("금액이 달라지면 새 키를 쓴다", async () => {
    serve();
    const button = await enter("10000");
    post.mockRejectedValue(apiError(409, "PRD_002_PRODUCT_NOT_AVAILABLE"));
    await userEvent.click(button);
    expect(await screen.findByText("판매가 중지된 상품입니다.")).toBeTruthy();

    for (let i = 0; i < 5; i++) {
      await userEvent.click(screen.getByRole("button", { name: "지우기" }));
    }
    for (const digit of "20000") await userEvent.click(screen.getByRole("button", { name: digit }));
    await userEvent.click(button);
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2));
    expect(keyOf(1)).not.toBe(keyOf(0));
  });

  it("가입상품은 코드가 아니라 이름을 보인다", async () => {
    const contract = { contractNumber: "3", status: "ACTIVE", subscriptionAmount: "10000.00" };
    serve({
      contracts: [
        { ...contract, productCode: "j-farm" },
        { ...contract, contractNumber: "4", productCode: "old-one" },
      ],
    });
    renderWithClient(<ContractsPage />);
    expect(await screen.findByText("J팜 농장")).toBeTruthy();
    expect(screen.getByText("예적금 상품")).toBeTruthy();
    expect(screen.queryByText(/j-farm|old-one/)).toBeNull();
  });

  it("가입상품을 불러오지 못하면 없다고 하지 않는다", async () => {
    get.mockRejectedValue(new Error("down"));
    renderWithClient(<ContractsPage />);
    expect(await screen.findByText("가입상품을 불러오지 못했습니다.")).toBeTruthy();
    expect(screen.queryByText("가입한 상품이 없어요")).toBeNull();
  });
});

describe("로그인", () => {
  async function tryLogin(status: number, code: string) {
    post.mockRejectedValueOnce(apiError(status, code));
    renderWithClient(<LoginIdPage />);
    await userEvent.type(screen.getByLabelText("로그인ID"), "kim01");
    await userEvent.type(screen.getByLabelText("비밀번호"), "x");
    await userEvent.click(screen.getByRole("button", { name: "로그인" }));
  }

  it("잠기면 30분 안내와 돌아가는 버튼을 보인다", async () => {
    await tryLogin(423, "AUTH_002_ACCOUNT_LOCKED");
    expect(await screen.findByText("계정이 잠겼습니다")).toBeTruthy();
    expect(screen.getByText(/30분 뒤/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "로그인 화면으로" }));
    expect(screen.getByLabelText("로그인ID")).toBeTruthy();
  });

  it("서버 장애를 비밀번호 오류로 보이지 않는다", async () => {
    await tryLogin(500, "COMMON_006_INTERNAL_ERROR");
    expect(await screen.findByText(/일시적인 오류/)).toBeTruthy();
    expect(screen.queryByText(/일치하지 않습니다/)).toBeNull();
  });

  it("동작하지 않는 비밀번호 재설정이 없다", () => {
    renderWithClient(<LoginIdPage />);
    expect(screen.queryByText(/재설정/)).toBeNull();
  });
});
