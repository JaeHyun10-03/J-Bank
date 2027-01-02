import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import AdminAccountPage from "@/app/admin/(console)/accounts/[accountId]/page";
import AdminAuditLogsPage from "@/app/admin/(console)/audit-logs/page";
import AdminCustomersPage from "@/app/admin/(console)/customers/page";
import AdminReleasesPage from "@/app/admin/(console)/releases/page";
import AdminSuspiciousPage from "@/app/admin/(console)/suspicious/page";
import { adminClient } from "@/lib/admin/client";
import type { Role } from "@/lib/admin/labels";
import { OperatorProvider } from "@/lib/admin/operator";
import { apiError, lateResponse, networkError, ok } from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => "/admin",
  useParams: () => ({ accountId: "5" }),
  useSearchParams: () => new URLSearchParams(window.location.search),
}));

const get = jest.spyOn(adminClient, "get");
const post = jest.spyOn(adminClient, "post");
const patch = jest.spyOn(adminClient, "patch");
const refreshOperator = jest.fn();

function show(role: Role, page: React.ReactNode, operatorId = "1") {
  return render(
    <OperatorProvider
      operator={{ operatorId, loginId: "me", role, passwordChangeRequired: false }}
      refreshOperator={refreshOperator}
    >
      {page}
    </OperatorProvider>,
  );
}

let account: Record<string, unknown>;
let releases: Record<string, unknown>[];
let cases: Record<string, unknown>[];

beforeEach(() => {
  jest.resetAllMocks();
  window.history.replaceState(null, "", "/admin");
  account = { accountId: "5", accountNumber: "110-000005-1", status: "ACTIVE", customerId: "9", customerName: "김고객" };
  releases = [
    { releaseRequestId: "1", status: "PENDING", requestedBy: "1", requestedByLoginId: "me", accountNumber: "110-1", accountId: "1" },
    { releaseRequestId: "2", status: "PENDING", requestedBy: "2", requestedByLoginId: "other", accountNumber: "110-2", accountId: "2" },
    { releaseRequestId: "3", status: "APPROVED", requestedBy: "2", requestedByLoginId: "other", accountNumber: "110-3", accountId: "3" },
  ];
  cases = [
    { suspiciousTransactionId: "1", status: "OPEN", accountId: "1", accountNumber: "110-1" },
    { suspiciousTransactionId: "2", status: "INVESTIGATING", assignedTo: "1", accountId: "1", accountNumber: "110-1" },
    { suspiciousTransactionId: "3", status: "INVESTIGATING", assignedTo: "2", accountId: "1", accountNumber: "110-1" },
    { suspiciousTransactionId: "4", status: "CLEARED", assignedTo: "1", accountId: "1", accountNumber: "110-1" },
  ];
  get.mockImplementation(async (url: string) => {
    if (url.endsWith("/transactions") && !url.includes("suspicious")) return ok({ content: [] });
    if (url.includes("/accounts/")) return ok(account);
    if (url.endsWith("release-requests")) return ok({ content: releases });
    if (url.endsWith("suspicious-transactions")) return ok({ content: cases });
    return ok({ content: [] });
  });
});

const buttons = () =>
  screen.getAllByRole("button").map((button) => button.textContent ?? "");

describe("계좌 처리", () => {
  it("거래내역에 상품 가입의 이름이 나온다", async () => {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/transactions")
        ? ok({ content: [{ transactionId: "7", type: "SUBSCRIPTION", direction: "OUT", amount: "1000.00", occurredAt: "2027-01-02T00:00:00Z" }] })
        : ok(account),
    );
    show("VIEWER", <AdminAccountPage />);
    expect(await screen.findByText("상품 가입 · 나감")).toBeTruthy();
  });

  it.each<[Role, string, string[]]>([
    ["VIEWER", "ACTIVE", []],
    ["DEMO", "ACTIVE", []],
    ["PROCESSOR", "ACTIVE", ["휴면 전환", "계좌 정지"]],
    ["ADMIN", "SUSPENDED", ["해제 요청", "휴면 전환"]],
    ["PROCESSOR", "DORMANT", ["해제 요청"]],
    ["PROCESSOR", "CLOSED", []],
  ])("%s가 %s 계좌에서 할 수 있는 일만 보인다", async (role, status, expected) => {
    account.status = status;
    show(role, <AdminAccountPage />);
    await screen.findByText("계좌 정보");
    await screen.findByText("거래가 없어요.");
    expect(screen.queryAllByRole("button").map((b) => b.textContent)).toEqual(expected);
  });

  const askSuspend = async () => {
    show("PROCESSOR", <AdminAccountPage />);
    await userEvent.click(await screen.findByRole("button", { name: "계좌 정지" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText("정지 사유"), " 도난 신고 ");
    return dialog;
  };

  it("무엇이 막히는지 알리고, 사유가 있어야 보내며, 두 번 눌러도 한 번만 보낸다", async () => {
    show("PROCESSOR", <AdminAccountPage />);
    await userEvent.click(await screen.findByRole("button", { name: "계좌 정지" }));
    const dialog = screen.getByRole("dialog");
    expect(dialog.textContent).toMatch(/새 입금·출금·이체가 바로 막혀요/);
    expect(dialog.textContent).toMatch(/인증을 기다리는 이체는 완료되지 않고 취소돼요/);
    expect(dialog.textContent).toMatch(/이미 접수된 입금은 그대로 반영돼요/);
    const send = within(dialog).getByRole("button", { name: "정지하기" }) as HTMLButtonElement;
    await userEvent.type(within(dialog).getByLabelText("정지 사유"), "   ");
    expect(send.disabled).toBe(true);

    const late = lateResponse();
    patch.mockReturnValue(late.promise as never);
    await userEvent.type(within(dialog).getByLabelText("정지 사유"), "도난 신고");
    // 화면이 다시 그려지기 전에 두 번 눌린 경우다.
    act(() => {
      send.click();
      send.click();
    });
    expect(patch).toHaveBeenCalledTimes(1);
    expect(patch).toHaveBeenCalledWith("/accounts/5/status", {
      targetStatus: "SUSPENDED",
      reason: "도난 신고",
    });
    account.status = "SUSPENDED";
    await act(async () => late.answer(ok(null)));
    expect(screen.queryByRole("dialog")).toBeNull();
    expect(await screen.findByRole("button", { name: "해제 요청" })).toBeTruthy();
  });

  it("보내는 동안에는 Esc로 닫히지 않는다", async () => {
    const dialog = await askSuspend();
    patch.mockReturnValue(new Promise(() => {}) as never);
    await userEvent.click(within(dialog).getByRole("button", { name: "정지하기" }));
    await userEvent.keyboard("{Escape}");
    expect(screen.getByRole("dialog")).toBeTruthy();
  });

  it("409면 이유를 알리고 최신 상태를 다시 받는다", async () => {
    const dialog = await askSuspend();
    patch.mockRejectedValue(apiError(409, "ACC_007_INVALID_STATUS_TRANSITION"));
    account.status = "CLOSED";
    await userEvent.click(within(dialog).getByRole("button", { name: "정지하기" }));
    expect(await within(dialog).findByText(/계좌 상태가 바뀌어 할 수 없어요/)).toBeTruthy();
    expect(await screen.findByText("해지")).toBeTruthy();
  });

  it("응답이 끊기면 성공도 실패도 단정하지 않고 다시 조회한다", async () => {
    const dialog = await askSuspend();
    patch.mockRejectedValue(networkError());
    get.mockClear();
    await userEvent.click(within(dialog).getByRole("button", { name: "정지하기" }));
    expect(await within(dialog).findByText(/처리됐는지 알 수 없어요/)).toBeTruthy();
    await waitFor(() => expect(get).toHaveBeenCalledWith("/admin/accounts/5", expect.anything()));
  });

  it("키보드만으로 창을 열고 닫으며, 닫으면 누르던 버튼으로 돌아온다", async () => {
    show("PROCESSOR", <AdminAccountPage />);
    const opener = await screen.findByRole("button", { name: "계좌 정지" });
    opener.focus();
    await userEvent.keyboard("{Enter}");
    expect(document.activeElement).toBe(screen.getByLabelText("정지 사유"));
    await userEvent.tab({ shift: true });
    expect(screen.getByRole("dialog").contains(document.activeElement)).toBe(true);
    await userEvent.keyboard("{Escape}");
    expect(document.activeElement).toBe(opener);
  });
});

describe("해제 승인", () => {
  it("본인이 한 요청에는 승인 버튼이 없고 취소만 있다", async () => {
    show("PROCESSOR", <AdminReleasesPage />);
    await screen.findByText("110-1");
    expect(buttons()).toEqual(["요청 취소", "반려", "승인"]);
    const mine = screen.getByText("110-1").closest("tr")!;
    expect(within(mine).queryByRole("button", { name: "승인" })).toBeNull();
  });

  it.each<Role>(["VIEWER", "DEMO"])("%s에게는 버튼이 없다", async (role) => {
    show(role, <AdminReleasesPage />);
    await screen.findByText("110-1");
    expect(screen.queryAllByRole("button")).toHaveLength(0);
  });

  it("그사이 다른 사람이 처리해 줄이 사라져도 이유가 남는다", async () => {
    show("PROCESSOR", <AdminReleasesPage />);
    await userEvent.click(await screen.findByRole("button", { name: "승인" }));
    post.mockRejectedValue(apiError(409, "COMMON_005_CONFLICT"));
    releases = [];
    await userEvent.click(screen.getByRole("button", { name: "승인하기" }));
    expect(await screen.findByText(/그사이 다른 운영자가 처리했거나/)).toBeTruthy();
    expect(await screen.findByText("해제 요청이 없어요.")).toBeTruthy();
    expect(screen.getByRole("dialog")).toBeTruthy();
    expect(refreshOperator).toHaveBeenCalled();
  });
});

describe("이상거래", () => {
  it.each<[Role, string[]]>([
    ["VIEWER", []],
    ["DEMO", []],
    ["PROCESSOR", ["맡기", "결론 내기"]],
    ["ADMIN", ["맡기", "결론 내기", "결론 내기"]],
  ])("%s에게는 %j만 보인다", async (role, expected) => {
    show(role, <AdminSuspiciousPage />);
    await waitFor(() => expect(screen.getAllByText("110-1")).toHaveLength(4));
    expect(screen.queryAllByRole("button").map((b) => b.textContent)).toEqual(expected);
  });

  it("메모와 고른 결론을 보낸다", async () => {
    show("PROCESSOR", <AdminSuspiciousPage />);
    await userEvent.click(await screen.findByRole("button", { name: "결론 내기" }));
    post.mockResolvedValue(ok(null) as never);
    await userEvent.click(screen.getByLabelText("의심 거래로 확정해요"));
    await userEvent.type(screen.getByLabelText("처리 메모"), "본인 부인");
    await userEvent.click(screen.getByRole("button", { name: "결론 저장" }));
    expect(post).toHaveBeenCalledWith("/admin/suspicious-transactions/2/conclude", {
      result: "CONFIRMED",
      memo: "본인 부인",
    });
  });
});

describe("고객 검색", () => {
  const found = (name: string) => ok({ content: [{ customerId: "1", name }], nextCursor: null });
  const search = async (keyword: string) => {
    await userEvent.clear(screen.getByLabelText("검색어"));
    await userEvent.type(screen.getByLabelText("검색어"), keyword);
    await userEvent.click(screen.getByRole("button", { name: "검색" }));
  };

  it("늦게 온 앞 검색의 결과가 지금 결과를 덮지 않는다", async () => {
    const slow = lateResponse();
    post.mockImplementation((async (_: string, body: { keyword?: string }) => {
      if (body.keyword === "느린") return slow.promise;
      return found(body.keyword === "빠른" ? "빠른결과" : "전체");
    }) as never);
    show("VIEWER", <AdminCustomersPage />);
    await screen.findByText("전체");
    await search("느린");
    await search("빠른");
    await screen.findByText("빠른결과");
    await act(async () => slow.answer(found("느린결과")));
    expect(screen.getByText("빠른결과")).toBeTruthy();
    expect(screen.queryByText("느린결과")).toBeNull();
    // 검색어는 주소에 남지 않는다.
    expect(window.location.href).not.toContain(encodeURIComponent("빠른"));
  });

  it("한 글자 이름은 보내지 않고, 체험에는 검색칸이 없다", async () => {
    post.mockResolvedValue(found("전체") as never);
    const view = show("VIEWER", <AdminCustomersPage />);
    await screen.findByText("전체");
    await search("김");
    expect(screen.getByText("이름은 두 글자부터 찾을 수 있어요.")).toBeTruthy();
    expect(post).toHaveBeenCalledTimes(1);
    view.unmount();
    show("DEMO", <AdminCustomersPage />);
    await screen.findByText("전체");
    expect(screen.queryByLabelText("검색어")).toBeNull();
  });
});

describe("감사로그", () => {
  it("이어 받는 동안 기간이 움직이지 않게 시작과 끝을 항상 보낸다", async () => {
    get.mockImplementation((async (_: string, config: { params: { cursor?: string } }) =>
      ok(
        config.params.cursor
          ? { content: [{ logId: 1, eventType: "LOGIN_FAILED" }], nextCursor: null }
          : { content: [{ logId: 2, eventType: "TRANSFER_COMPLETED" }], nextCursor: "다음" },
      )) as never);
    show("VIEWER", <AdminAuditLogsPage />);
    await userEvent.click(await screen.findByRole("button", { name: "더 보기" }));
    await waitFor(() => expect(get).toHaveBeenCalledTimes(2));
    const [first, second] = get.mock.calls.map(([, config]) => config!.params);
    expect(first.from).toMatch(/^\d{4}-\d{2}-\d{2}T00:00:00\+09:00$/);
    expect(first.to).toMatch(/T00:00:00\+09:00$/);
    expect(Date.parse(first.to) - Date.parse(first.from)).toBe(7 * 24 * 3600 * 1000);
    expect({ ...second, cursor: undefined }).toEqual({ ...first, cursor: undefined });
    expect(second.cursor).toBe("다음");
  });

  it("92일을 넘거나 거꾸로 된 기간은 보내지 않는다", async () => {
    window.history.replaceState(null, "", "/admin/audit-logs?from=2026-01-01&to=2026-04-03");
    const view = show("VIEWER", <AdminAuditLogsPage />);
    expect(await screen.findByText("기간은 92일까지 볼 수 있어요.")).toBeTruthy();
    view.unmount();
    window.history.replaceState(null, "", "/admin/audit-logs?from=2026-01-02&to=2026-01-01");
    show("VIEWER", <AdminAuditLogsPage />);
    expect(await screen.findByText("시작일이 끝일보다 늦어요.")).toBeTruthy();
    expect(get).not.toHaveBeenCalled();
  });

  it("상세의 이름과 값을 우리말로 보이고, 모르는 값은 그대로 보인다", async () => {
    get.mockResolvedValue(
      ok({
        content: [
          { logId: 1, eventType: "ACCOUNT_STATUS_CHANGED", detail: { previousStatus: "ACTIVE", newStatus: "SUSPENDED" } },
          { logId: 2, eventType: "SUSPICIOUS_CASE_CHANGED", detail: { newStatus: "INVESTIGATING" } },
          { logId: 3, eventType: "TRANSFER_COMPLETED", detail: { amount: "1000000.00", 새값: "NEW_VALUE" } },
        ],
      }) as never,
    );
    show("VIEWER", <AdminAuditLogsPage />);
    await screen.findByRole("table");
    expect(screen.getAllByRole("listitem").map((item) => item.textContent)).toEqual([
      "바꾸기 전 정상",
      "바꾼 뒤 정지",
      "바꾼 뒤 확인 중",
      "금액 1,000,000원",
      "새값 NEW_VALUE",
    ]);
  });

  it("체험에는 행위자·대상 조건과 상세·요청 번호가 없다", async () => {
    get.mockResolvedValue(ok({ content: [{ logId: 1, eventType: "LOGIN_FAILED" }] }) as never);
    show("DEMO", <AdminAuditLogsPage />);
    await screen.findByRole("table");
    for (const name of ["한 사람의 번호", "대상의 번호", "요청 번호"]) {
      expect(screen.queryByLabelText(name)).toBeNull();
    }
    expect(screen.queryByRole("columnheader", { name: "상세" })).toBeNull();
  });
});
