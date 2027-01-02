import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { InternalAxiosRequestConfig } from "axios";
import AdminCustomersPage from "@/app/admin/(console)/customers/page";
import AdminOperatorsPage from "@/app/admin/(console)/operators/page";
import AdminPasswordPage from "@/app/admin/(console)/password/page";
import AdminLoginPage from "@/app/admin/login/page";
import { AdminShell, OPERATOR_KEY } from "@/components/admin/admin-shell";
import { adminClient } from "@/lib/admin/client";
import { apiError } from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
let mockPathname = "/admin";
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => mockPathname,
  useSearchParams: () => new URLSearchParams(window.location.search),
}));

/** 진짜 adminClient에 가짜 서버를 물린다. 토큰과 401 처리까지 함께 확인하기 위해서다. */
type Answer = (config: InternalAxiosRequestConfig) => unknown;
let server: Record<string, Answer>;
const calls: InternalAxiosRequestConfig[] = [];

const me = (role: string, operatorId = "1", passwordChangeRequired = false) => () => ({
  operatorId,
  loginId: `op-${operatorId}`,
  role,
  passwordChangeRequired,
});

function open(pathname: string, page: React.ReactNode, client = new QueryClient()) {
  mockPathname = pathname.split("?")[0];
  window.history.replaceState(null, "", pathname);
  return {
    client,
    ...render(
      <QueryClientProvider client={client}>
        <AdminShell>{page}</AdminShell>
      </QueryClientProvider>,
    ),
  };
}

beforeEach(() => {
  jest.resetAllMocks();
  calls.length = 0;
  server = { "get /admin/me": me("ADMIN") };
  adminClient.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    calls.push(config);
    const answer = server[`${config.method} ${config.url}`];
    if (!answer) throw apiError(404, "COMMON_004_NOT_FOUND");
    const data = await answer(config);
    return { data: { success: true, data }, status: 200, statusText: "OK", headers: {}, config };
  };
});

const fail = (status: number, code: string): Answer => () => {
  throw apiError(status, code);
};

describe("어드민 틀", () => {
  it.each([
    ["VIEWER", ["요약", "고객·계좌", "이상거래", "해제 승인", "고액현금거래", "일마감", "배치 현황", "감사로그", "서버 로그", "내 비밀번호"]],
    ["PROCESSOR", ["요약", "고객·계좌", "이상거래", "해제 승인", "고액현금거래", "일마감", "배치 현황", "감사로그", "서버 로그", "내 비밀번호"]],
    ["ADMIN", ["요약", "고객·계좌", "이상거래", "해제 승인", "고액현금거래", "일마감", "배치 현황", "감사로그", "서버 로그", "운영자", "내 비밀번호"]],
    ["DEMO", ["요약", "고객·계좌", "이상거래", "해제 승인", "고액현금거래", "일마감", "배치 현황", "감사로그"]],
  ])("%s에게는 할 수 있는 메뉴만 보인다", async (role, expected) => {
    server["get /admin/me"] = me(role);
    open("/admin", null);
    const menu = await screen.findByRole("navigation", { name: "어드민 메뉴" });
    expect(within(menu).getAllByRole("link").map((link) => link.textContent)).toEqual(expected);
    expect(!!screen.queryByText(/체험 중이에요/)).toBe(role === "DEMO");
  });

  it("역할을 확인하기 전에는 안쪽 화면을 그리지 않는다", () => {
    server["get /admin/me"] = () => new Promise(() => {});
    open("/admin", <p>안쪽</p>);
    expect(screen.queryByText("안쪽")).toBeNull();
    expect(screen.getByRole("status")).toBeTruthy();
  });

  it("임시 비밀번호면 메뉴를 숨기고 비밀번호 화면으로 보낸다", async () => {
    server["get /admin/me"] = me("PROCESSOR", "1", true);
    open("/admin/releases", <p>안쪽</p>);
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/admin/password"));
    expect(screen.queryByText("안쪽")).toBeNull();
    expect(screen.queryByRole("navigation")).toBeNull();
  });

  it("세션이 끝나면 보던 주소를 들고 로그인으로 간다", async () => {
    server["post /admin/customers/search"] = fail(401, "COMMON_002_UNAUTHORIZED");
    open("/admin/customers?x=1", <AdminCustomersPage />);
    await waitFor(() =>
      expect(router.replace).toHaveBeenCalledWith(
        `/admin/login?next=${encodeURIComponent("/admin/customers?x=1")}`,
      ),
    );
    // 고객 토큰을 재발급하려 하지 않는다.
    expect(calls.some((call) => call.url?.includes("refresh"))).toBe(false);
  });

  it("바꾸는 요청에는 고객이 아니라 운영자의 위조 방지 토큰을 붙인다", async () => {
    document.cookie = "XSRF-TOKEN=customer";
    document.cookie = "OPERATOR-XSRF-TOKEN=operator";
    server["post /admin/auth/logout"] = () => null;
    open("/admin", null);
    await userEvent.click(await screen.findByRole("button", { name: "로그아웃" }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/admin/login"));
    const logout = calls.find((call) => call.url === "/admin/auth/logout");
    expect(logout?.headers.get("X-CSRF-TOKEN")).toBe("operator");
  });

  it("로그아웃에 실패하면 나갔다고 보이지 않는다", async () => {
    server["post /admin/auth/logout"] = fail(500, "COMMON_006_INTERNAL_ERROR");
    open("/admin", null);
    await userEvent.click(await screen.findByRole("button", { name: "로그아웃" }));
    expect(await screen.findByRole("alert")).toBeTruthy();
    expect(router.replace).not.toHaveBeenCalled();
  });

  it("다른 운영자로 바뀌면 앞 사람이 보던 자료를 지우고 다시 받는다", async () => {
    const customer = (name: string) => () => ({
      content: [{ customerId: "7", name, loginId: "c" }],
      nextCursor: null,
    });
    server["post /admin/customers/search"] = customer("앞사람이본고객");
    const { client } = open("/admin/customers", <AdminCustomersPage />);
    await screen.findByText("앞사람이본고객");
    await userEvent.type(screen.getByLabelText("검색어"), "앞사");
    await userEvent.click(screen.getByRole("button", { name: "검색" }));
    await screen.findByText("검색 결과");

    // 다른 탭에서 다른 운영자로 로그인한 뒤 이 탭으로 돌아왔다.
    server["get /admin/me"] = me("VIEWER", "2");
    server["post /admin/customers/search"] = () => new Promise(() => {});
    await act(() => client.refetchQueries({ queryKey: OPERATOR_KEY }));
    expect(await screen.findByText(/op-2/)).toBeTruthy();
    expect(screen.queryByText("앞사람이본고객")).toBeNull();
    expect((screen.getByLabelText("검색어") as HTMLInputElement).value).toBe("");
  });
});

describe("어드민 로그인", () => {
  const show = (search = "") => {
    window.history.replaceState(null, "", `/admin/login${search}`);
    render(
      <QueryClientProvider client={new QueryClient()}>
        <AdminLoginPage />
      </QueryClientProvider>,
    );
  };
  const submit = async () => {
    await userEvent.type(screen.getByLabelText("운영자 아이디"), "admin");
    await userEvent.type(screen.getByLabelText("비밀번호"), "password-1234");
    await userEvent.click(screen.getByRole("button", { name: "로그인" }));
  };

  it("보던 어드민 화면으로 돌아가고 바깥 주소는 쓰지 않는다", async () => {
    server["post /admin/auth/login"] = () => ({});
    show("?next=%2Fadmin%2Freleases%3Fstatus%3DPENDING");
    await submit();
    await waitFor(() =>
      expect(router.replace).toHaveBeenCalledWith("/admin/releases?status=PENDING"),
    );
  });

  it("바깥 주소가 들어 있으면 요약으로 간다", async () => {
    server["post /admin/auth/login"] = () => ({});
    show("?next=https%3A%2F%2Fevil.example%2Fadmin%2F");
    await submit();
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/admin"));
  });

  it("틀리거나 잠기면 이유를 알리고 비밀번호를 비운다", async () => {
    server["post /admin/auth/login"] = fail(401, "AUTH_001_INVALID_CREDENTIALS");
    show();
    await submit();
    expect(await screen.findByText("아이디 또는 비밀번호가 맞지 않아요.")).toBeTruthy();
    expect((screen.getByLabelText("비밀번호") as HTMLInputElement).value).toBe("");
    expect(router.replace).not.toHaveBeenCalled();
  });

  it("체험이 꺼져 있으면 알려 준다", async () => {
    show();
    await userEvent.click(screen.getByRole("button", { name: "체험으로 둘러보기" }));
    expect(await screen.findByText("지금은 체험을 열어 두지 않았어요.")).toBeTruthy();
  });
});

describe("운영자와 비밀번호", () => {
  const row = (operatorId: string, role: string) => ({
    operatorId,
    loginId: `op-${operatorId}`,
    role,
    status: "ACTIVE",
    passwordChangeRequired: false,
    createdAt: "2026-12-29T00:00:00Z",
  });

  it("자기 자신과 체험 계정에는 바꾸는 버튼이 없다", async () => {
    server["get /admin/operators"] = () => [row("1", "ADMIN"), row("2", "VIEWER"), row("3", "DEMO")];
    open("/admin/operators", <AdminOperatorsPage />);
    await screen.findByText("op-2");
    expect(screen.getAllByRole("button", { name: "역할 변경" })).toHaveLength(1);
    expect(screen.getAllByRole("button", { name: "중지" })).toHaveLength(1);
  });

  it("관리자가 아니면 목록을 부르지 않는다", async () => {
    server["get /admin/me"] = me("PROCESSOR");
    open("/admin/operators", <AdminOperatorsPage />);
    expect(await screen.findByText("관리자만 볼 수 있어요.")).toBeTruthy();
    expect(calls.some((call) => call.url === "/admin/operators")).toBe(false);
  });

  it("짧거나 한글로 72바이트를 넘는 임시 비밀번호는 보내지 않는다", async () => {
    server["get /admin/operators"] = () => [];
    open("/admin/operators", <AdminOperatorsPage />);
    await userEvent.click(await screen.findByRole("button", { name: "운영자 추가" }));
    await userEvent.type(screen.getByLabelText("아이디"), "new");
    const password = screen.getByLabelText("임시 비밀번호");
    await userEvent.type(password, "12345678901");
    await userEvent.click(screen.getByRole("button", { name: "추가하기" }));
    expect(await screen.findByText("12자 이상이어야 해요.")).toBeTruthy();
    await userEvent.clear(password);
    await userEvent.type(password, "가".repeat(25));
    await userEvent.click(screen.getByRole("button", { name: "추가하기" }));
    expect(await screen.findByText(/너무 길어요/)).toBeTruthy();
    expect(calls.some((call) => call.method === "post")).toBe(false);
  });

  it("이미 있는 아이디면 이유를 알리고 목록을 다시 받는다", async () => {
    server["get /admin/operators"] = () => [row("1", "ADMIN")];
    server["post /admin/operators"] = fail(409, "ACC_011_DUPLICATE_LOGIN_ID");
    open("/admin/operators", <AdminOperatorsPage />);
    await userEvent.click(await screen.findByRole("button", { name: "운영자 추가" }));
    await userEvent.type(screen.getByLabelText("아이디"), "op-1");
    await userEvent.type(screen.getByLabelText("임시 비밀번호"), "temporary-pass-1");
    const before = calls.filter((call) => call.url === "/admin/operators" && call.method === "get").length;
    await userEvent.click(screen.getByRole("button", { name: "추가하기" }));
    expect(await within(screen.getByRole("dialog")).findByText(/이미 있는 아이디예요/)).toBeTruthy();
    await waitFor(() =>
      expect(
        calls.filter((call) => call.url === "/admin/operators" && call.method === "get").length,
      ).toBe(before + 1),
    );
  });

  it("역할을 바꾸지 않았으면 보낼 수 없다", async () => {
    server["get /admin/operators"] = () => [row("2", "VIEWER")];
    open("/admin/operators", <AdminOperatorsPage />);
    await userEvent.click(await screen.findByRole("button", { name: "역할 변경" }));
    const send = screen.getByRole("button", { name: "역할 바꾸기" }) as HTMLButtonElement;
    expect(send.disabled).toBe(true);
    await userEvent.selectOptions(screen.getByLabelText("역할"), "PROCESSOR");
    expect(send.disabled).toBe(false);
  });

  it("새 비밀번호가 지금과 같거나 확인과 다르면 보내지 않는다", async () => {
    open("/admin/password", <AdminPasswordPage />);
    await userEvent.type(await screen.findByLabelText("현재 비밀번호"), "same-password-1");
    await userEvent.type(screen.getByLabelText("새 비밀번호"), "same-password-1");
    await userEvent.type(screen.getByLabelText("새 비밀번호 확인"), "other-password-1");
    await userEvent.click(screen.getByRole("button", { name: "비밀번호 바꾸기" }));
    expect(await screen.findByText("지금 비밀번호와 달라야 해요.")).toBeTruthy();
    expect(screen.getByText("새 비밀번호와 달라요.")).toBeTruthy();
    expect(calls.some((call) => call.method === "post")).toBe(false);
  });
});
