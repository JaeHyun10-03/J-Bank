import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import AdminAuditLogsPage from "@/app/admin/(console)/audit-logs/page";
import AdminBatchPage from "@/app/admin/(console)/batch/page";
import AdminReconciliationPage from "@/app/admin/(console)/batch/reconciliations/[reconciliationId]/page";
import AdminCtrReportsPage from "@/app/admin/(console)/ctr-reports/page";
import AdminServerLogsPage from "@/app/admin/(console)/server-logs/page";
import AdminSummaryPage from "@/app/admin/(console)/page";
import { adminClient } from "@/lib/admin/client";
import type { Role } from "@/lib/admin/labels";
import { OperatorProvider } from "@/lib/admin/operator";
import { apiError, lateResponse, ok } from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => "/admin/server-logs",
  useParams: () => ({ reconciliationId: "7" }),
  useSearchParams: () => new URLSearchParams(window.location.search),
}));

const get = jest.spyOn(adminClient, "get");
const post = jest.spyOn(adminClient, "post");

function show(page: React.ReactNode, role: Role = "VIEWER") {
  return render(
    <OperatorProvider
      operator={{ operatorId: "1", loginId: "me", role, passwordChangeRequired: false }}
      refreshOperator={jest.fn()}
    >
      {page}
    </OperatorProvider>,
  );
}

beforeEach(() => {
  jest.resetAllMocks();
  window.history.replaceState(null, "", "/admin");
});

const line = (message: string, more = {}) => ({
  at: "2027-01-01T01:40:37.786Z",
  source: "SERVER",
  level: "INFO",
  message,
  truncated: false,
  ...more,
});
const logs = (...content: unknown[]) => ok({ content, nextCursor: null }) as never;
const sent = (call = 0) => post.mock.calls[call][1] as Record<string, unknown>;
const search = () => userEvent.click(screen.getByRole("button", { name: "검색" }));

describe("서버 로그", () => {
  it("체험 계정은 주소로 들어와도 볼 수 없고 요청도 보내지 않는다", () => {
    show(<AdminServerLogsPage />, "DEMO");
    expect(screen.getByText(/체험 계정으로는 서버 로그를 볼 수 없어요/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "검색" })).toBeNull();
    expect(post).not.toHaveBeenCalled();
  });

  it("감사로그에서 그 요청의 앞뒤 5분으로 이어진다", async () => {
    get.mockResolvedValue(
      ok({
        content: [
          { logId: "1", eventType: "TRANSFER_COMPLETED", requestId: "req-1", occurredAt: "2027-01-01T01:40:37.786Z" },
          { logId: "2", eventType: "INTEREST_PAID", requestId: null, occurredAt: "2027-01-01T01:40:37Z" },
        ],
      }) as never,
    );
    const { unmount } = show(<AdminAuditLogsPage />);
    const link = await screen.findByRole("link", { name: "req-1" });
    expect(screen.getAllByRole("link")).toHaveLength(1);
    const href = link.getAttribute("href")!;
    unmount();

    window.history.replaceState(null, "", href);
    post.mockResolvedValue(logs(line("이체 기록")));
    show(<AdminServerLogsPage />);
    await screen.findByText("이체 기록");
    expect(sent()).toMatchObject({
      requestId: "req-1",
      from: "2027-01-01T10:35:37+09:00",
      to: "2027-01-01T10:45:37+09:00",
    });
  });

  it("검색어는 보내되 주소에 남기지 않는다", async () => {
    post.mockResolvedValue(logs());
    show(<AdminServerLogsPage />);
    await screen.findByText(/로그는 15일 동안만 보관해요/);
    await userEvent.type(screen.getByLabelText("검색어"), "홍길동");
    await userEvent.selectOptions(screen.getByLabelText("종류"), "BATCH");
    await search();
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2));
    expect(sent(1)).toMatchObject({ keyword: "홍길동", source: "BATCH" });
    expect(router.replace).toHaveBeenCalledWith("/admin/server-logs?source=BATCH", expect.anything());
  });

  it("같은 조건으로 다시 눌러도 새로 찾는다", async () => {
    post.mockResolvedValueOnce(logs(line("처음"))).mockResolvedValueOnce(logs(line("나중")));
    show(<AdminServerLogsPage />);
    await screen.findByText("처음");
    await search();
    await screen.findByText("나중");
    expect(screen.queryByText("처음")).toBeNull();
  });

  it("등급을 고르면 DB 상세 줄이 빠진다고 알린다", async () => {
    post.mockResolvedValue(logs());
    show(<AdminServerLogsPage />);
    expect(screen.queryByText(/DETAIL/)).toBeNull();
    await userEvent.selectOptions(screen.getByLabelText("등급"), "ERROR");
    expect(screen.getByText(/DB 오류의 상세\(DETAIL\) 줄은 빠져요/)).toBeTruthy();
    await userEvent.selectOptions(screen.getByLabelText("종류"), "SERVER");
    expect(screen.queryByText(/DETAIL/)).toBeNull();
  });

  it.each([
    [503, "COMMON_011_SERVICE_UNAVAILABLE", /로그 수집이 꺼져 있을 수 있어요/],
    [429, "COMMON_010_TOO_MANY_REQUESTS", /다른 로그 검색이 진행 중이에요/],
  ])("%s이면 이유를 알리고 빈 결과로 보이지 않으며 스스로 다시 부르지 않는다", async (status, code, message) => {
    post.mockRejectedValue(apiError(status, code));
    show(<AdminServerLogsPage />);
    await screen.findByText(message);
    expect(screen.queryByText(/조건에 맞는 로그가 없어요/)).toBeNull();
    expect(post).toHaveBeenCalledTimes(1);

    post.mockResolvedValue(logs(line("돌아옴")));
    await userEvent.click(screen.getByRole("button", { name: "다시 불러오기" }));
    await screen.findByText("돌아옴");
  });

  it("늦게 온 앞 검색의 응답이 새 결과를 덮지 않는다", async () => {
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise as never).mockResolvedValueOnce(logs(line("새 결과")));
    show(<AdminServerLogsPage />);
    await userEvent.type(screen.getByLabelText("요청 번호"), "req-2");
    await search();
    await screen.findByText("새 결과");
    await act(async () => late.answer(logs(line("앞 결과"))));
    expect(screen.queryByText("앞 결과")).toBeNull();
    expect(screen.getByText("새 결과")).toBeTruthy();
  });

  it("스택은 접어 두고, 내용은 HTML로 해석하지 않는다", async () => {
    post.mockResolvedValue(
      logs(
        line("<script>alert(1)</script><b>굵게</b>", {
          level: "ERROR",
          requestId: "req-3",
          errorType: "java.lang.IllegalStateException",
          stackTrace: "at com.jbank.A<img src=x>",
          truncated: true,
        }),
      ),
    );
    const { container } = show(<AdminServerLogsPage />);
    await screen.findByText("<script>alert(1)</script><b>굵게</b>");
    expect(container.querySelector("script, b, img")).toBeNull();
    const details = container.querySelector("details")!;
    expect(details.open).toBe(false);
    await userEvent.click(screen.getByText("스택 보기"));
    expect(details.open).toBe(true);
    expect(details.textContent).toContain("at com.jbank.A<img src=x>");
    expect(screen.getByText("2027-01-01 10:40:37,786")).toBeTruthy();
    expect(screen.getByText("길어서 뒤를 잘랐어요.")).toBeTruthy();
  });

  it("다음 쪽은 같은 조건에 받은 위치를 붙여 이어 받는다", async () => {
    post
      .mockResolvedValueOnce(ok({ content: [line("첫 줄")], nextCursor: "c1" }) as never)
      .mockResolvedValueOnce(logs(line("둘째 줄")));
    window.history.replaceState(null, "", "/admin/server-logs?source=DATABASE");
    show(<AdminServerLogsPage />);
    await screen.findByText("첫 줄");
    await userEvent.click(screen.getByRole("button", { name: "더 보기" }));
    await screen.findByText("둘째 줄");
    expect(screen.getByText("첫 줄")).toBeTruthy();
    expect(sent(1)).toMatchObject({ source: "DATABASE", cursor: "c1" });
  });

  it.each([
    ["2027-01-01T00:00:00", "2027-01-02T00:00:01", /24시간까지/],
    ["2027-01-02T00:00:00", "2027-01-01T00:00:00", /시작이 끝보다 늦어요/],
  ])("기간이 잘못되면(%s~%s) 보내지 않는다", (from, to, message) => {
    window.history.replaceState(null, "", `/admin/server-logs?from=${from}&to=${to}`);
    show(<AdminServerLogsPage />);
    expect(screen.getByText(message)).toBeTruthy();
    expect(post).not.toHaveBeenCalled();
  });
});

describe("요약의 경고", () => {
  const summary = (more: object) =>
    get.mockResolvedValue(
      ok({
        openSuspiciousTransactions: 0,
        pendingReleaseRequests: 0,
        suspendedAccounts: 0,
        failedBatchJobs: 0,
        reconciliation: "OK",
        ...more,
      }) as never,
    );

  it("실패한 배치와 어긋난 장부를 알리고 배치 현황으로 잇는다", async () => {
    summary({ failedBatchJobs: 2, reconciliation: "PROBLEM" });
    show(<AdminSummaryPage />);
    const alert = await screen.findByRole("alert");
    expect(alert.textContent).toContain("배치 작업 2개가 실패했어요.");
    expect(alert.textContent).toContain("원장 대사에서 맞지 않는 값이 나왔어요.");
    expect(within(alert).getByRole("link").getAttribute("href")).toBe("/admin/batch");
  });

  it.each([
    ["OK", "정상"],
    ["NO_RECORD", "기록 없음"],
  ])("대사가 %s이면 경고하지 않고 %s으로 보인다", async (reconciliation, text) => {
    summary({ reconciliation });
    show(<AdminSummaryPage />);
    await screen.findByText(text);
    expect(screen.queryByRole("alert")).toBeNull();
  });
});

describe("배치 현황", () => {
  it("실행한 적 없는 작업과 건너뛴 실행을 성공으로 보이지 않는다", async () => {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/batch/jobs")
        ? ok([
            { job: "CTR_DETECTION" },
            { job: "LEDGER_RECONCILIATION", lastExecution: { status: "NOT_CHECKED" } },
            { job: "INTEREST_MATURITY", lastExecution: { status: "FAILED", runDate: "2027-01-01" } },
          ])
        : ok({ content: [] }),
    );
    show(<AdminBatchPage />);
    const table = await screen.findByRole("table", { name: "작업별 마지막 실행" });
    const rows = within(table).getAllByRole("row").slice(1);
    expect(rows[0].textContent).toContain("실행한 적 없음");
    expect(rows[1].textContent).toContain("건너뜀");
    expect(rows[2].textContent).toMatch(/실패.*2027-01-01/);
    expect(screen.queryByText("성공")).toBeNull();
    expect(await screen.findByText("아직 대사한 기록이 없어요.")).toBeTruthy();
  });

  it("어긋난 계좌의 차이와 다 보이지 않은 건수를 알린다", async () => {
    get.mockResolvedValue(
      ok({
        result: { problem: true, checkedAccounts: 200, mismatchedAccounts: 101, transferBalanced: true, staleCreditCount: 0 },
        mismatches: [{ accountId: "42", cachedBalance: "70.00", ledgerBalance: "0.00" }],
      }) as never,
    );
    show(<AdminReconciliationPage />);
    expect((await screen.findByRole("link", { name: "42" })).getAttribute("href")).toBe("/admin/accounts/42");
    expect(get.mock.calls[0][0]).toBe("/admin/reconciliations/7");
    expect(screen.getByText(/100개가 더 있어요/)).toBeTruthy();
    expect(screen.getByRole("table", { name: "어긋난 계좌" }).textContent).toMatch(/계좌의 잔액70원원장의 합0원차이70원$/);
  });
});

describe("고액현금거래", () => {
  it("보내지 않는 목업임을 알리고, 거꾸로 된 기간은 조회하지 않는다", async () => {
    get.mockResolvedValue(ok({ content: [] }) as never);
    show(<AdminCtrReportsPage />);
    expect(screen.getByText(/실제 보고 기관에는 보내지 않는 목업/)).toBeTruthy();
    await screen.findByText("기간 안에 보고대상이 없어요.");
    await userEvent.type(screen.getByLabelText("시작일"), "2027-01-02");
    await userEvent.type(screen.getByLabelText("끝일"), "2027-01-01");
    await userEvent.click(screen.getByRole("button", { name: "조회" }));
    expect(screen.getByText("시작일이 끝일보다 늦어요.")).toBeTruthy();
    expect(router.replace).not.toHaveBeenCalled();
    expect(get).toHaveBeenCalledTimes(1);
  });
});
