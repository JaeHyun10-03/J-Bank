import { act, cleanup, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import DetailPage from "@/app/scheduled-transfers/[scheduledTransferId]/page";
import NewPage from "@/app/scheduled-transfers/new/page";
import ListPage from "@/app/scheduled-transfers/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { clearUnresolved } from "@/lib/money-request";
import { firstDueDate, startDateRange, todayInSeoul } from "@/lib/scheduled-transfers";
import {
  apiError,
  browserMoveTo,
  fakeAccount,
  lateResponse,
  networkError,
  ok,
  renderWithClient,
} from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({ scheduledTransferId: "9" }),
}));
jest.mock("../lib/api-client", () => ({ apiClient: { get: jest.fn(), post: jest.fn() } }));
const get = apiClient.get as jest.Mock;
const post = apiClient.post as jest.Mock;

const item = {
  scheduledTransferId: "9",
  status: "ACTIVE",
  repeatType: "MONTHLY",
  dayOfMonth: 31,
  nextDueDate: "2027-02-28",
  amount: "50000.00",
  recipientName: "이서연",
  fromAccountNumber: "110-000001-1",
  toAccountNumber: "110-000002-3",
  lastRun: {
    dueDate: "2027-01-31",
    status: "FAILED",
    attemptedAt: "2027-02-01T00:10:00Z",
    failureCode: "TXN_001_INSUFFICIENT_BALANCE",
  },
};
const page = (content: object[]) => ok({ content, page: 0, totalPages: 1 });

beforeEach(() => {
  jest.resetAllMocks();
  clearUnresolved();
  useAuthStore.setState({ customerId: "1", name: "김테스트" });
});

describe("날짜 규칙", () => {
  it("한국 날짜로 내일부터 1년 뒤까지 고를 수 있다", () => {
    expect(todayInSeoul(new Date("2026-12-24T15:00:00Z"))).toBe("2026-12-25");
    expect(startDateRange("2026-12-31")).toEqual({ min: "2027-01-01", max: "2027-12-31" });
    expect(startDateRange("2028-02-29").max).toBe("2029-02-28");
  });

  it.each([
    ["ONCE", "2027-01-15", 1, "2027-01-15"],
    ["MONTHLY", "2027-01-15", 15, "2027-01-15"],
    ["MONTHLY", "2027-01-15", 14, "2027-02-14"],
    ["MONTHLY", "2027-02-01", 31, "2027-02-28"],
    ["MONTHLY", "2028-02-01", 31, "2028-02-29"],
    ["MONTHLY", "2026-12-31", 30, "2027-01-30"],
  ] as const)("%s %s 매달 %s일의 첫 실행일은 %s", (type, start, day, expected) => {
    expect(firstDueDate(type, start, day)).toBe(expected);
  });
});

describe("등록", () => {
  async function toConfirm({ monthly = false, amount = "5" } = {}) {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/accounts") ? ok({ content: [fakeAccount(1), fakeAccount(2)] }) : ok([]),
    );
    post.mockResolvedValueOnce(ok({ recipientName: "이서연" }));
    renderWithClient(<NewPage />);
    await userEvent.click(await screen.findByRole("button", { name: /110-000001-1/ }));
    await userEvent.type(screen.getByLabelText("받는 계좌번호"), "1100000023");
    expect(await screen.findByText("이서연")).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "다음" }));
    for (const digit of amount) await userEvent.click(screen.getByRole("button", { name: digit }));
    await userEvent.click(screen.getByRole("button", { name: "다음" }));
    if (monthly) await userEvent.click(screen.getByRole("radio", { name: "매달" }));
    expect(screen.getByText(/서버가 꺼진 날이면 다음 운영일에 보내요/)).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "다음" }));
  }
  const register = () => userEvent.click(screen.getByRole("button", { name: "등록하기" }));
  const sent = () => post.mock.calls.filter(([url]) => url === "/scheduled-transfers");

  it("예금주·금액·첫 실행일·안내를 보여준 뒤 등록한다", async () => {
    await toConfirm({ monthly: true });
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(
      "이서연님에게매달 5원을 보낼까요?",
    );
    expect(screen.getByText("첫 실행일")).toBeTruthy();
    expect(screen.getByText("종료일")).toBeTruthy();
    expect(screen.getByText(/서버가 꺼진 날이면 다음 운영일에 보내요/)).toBeTruthy();
    expect(sent()).toHaveLength(0);

    post.mockResolvedValueOnce(ok({ ...item }));
    await register();
    expect(await screen.findByText(/보내도록 등록했어요/)).toBeTruthy();
    expect(sent()[0][1]).toMatchObject({
      fromAccountNumber: "110-000001-1",
      toAccountNumber: "110-000002-3",
      amount: 5,
      repeatType: "MONTHLY",
      dayOfMonth: expect.any(Number),
    });
  });

  it("한 번만 보내는 예약에는 반복일과 종료일을 보내지 않는다", async () => {
    await toConfirm();
    post.mockResolvedValueOnce(ok({ ...item, repeatType: "ONCE" }));
    await register();
    expect(sent()[0][1]).toMatchObject({ repeatType: "ONCE", dayOfMonth: undefined, endDate: undefined });
  });

  it("고액은 인증해야 등록된 것으로 보인다", async () => {
    await toConfirm({ amount: "11000000" });
    post.mockResolvedValueOnce(ok({ ...item, status: "PENDING_OTP", demoOtpCode: "482910" }));
    await register();
    expect(await screen.findByText("데모용 인증번호 482910")).toBeTruthy();
    expect(screen.queryByText(/등록했어요/)).toBeNull();

    post.mockRejectedValueOnce(apiError(400, "AUTH_004_OTP_MISMATCH"));
    await userEvent.type(screen.getByLabelText("인증번호"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(await screen.findByText("인증번호가 일치하지 않습니다.")).toBeTruthy();

    post.mockResolvedValueOnce(ok({ ...item, status: "ACTIVE" }));
    await userEvent.type(screen.getByLabelText("인증번호"), "482910");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(await screen.findByText(/등록했어요/)).toBeTruthy();
  });

  async function toOtp() {
    await toConfirm({ amount: "11000000" });
    post.mockResolvedValueOnce(ok({ ...item, status: "PENDING_OTP" }));
    await register();
  }
  const verify = async () => {
    await userEvent.type(await screen.findByLabelText("인증번호"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
  };
  /** 예약 상세만 정한 대로 답한다. */
  const serveSaved = (answer: () => Promise<unknown>) =>
    get.mockImplementation(async (url: string) =>
      url === "/scheduled-transfers/9"
        ? answer()
        : ok({ content: [fakeAccount(1), fakeAccount(2)] }),
    );

  it.each([
    [410, "AUTH_005_OTP_EXPIRED"],
    [409, "TXN_005_TRANSACTION_NOT_PENDING"],
  ])("인증이 %s으로 끝나고 취소된 예약이면 새 멱등키로 다시 등록한다", async (status, code) => {
    await toOtp();
    serveSaved(async () => ok({ ...item, status: "CANCELLED" }));
    post.mockRejectedValueOnce(apiError(status, code));
    await verify();
    expect(await screen.findByText(/예약이 등록되지 않았어요/)).toBeTruthy();

    await userEvent.click(screen.getByRole("button", { name: "다시 등록하기" }));
    post.mockResolvedValueOnce(ok({ ...item, status: "PENDING_OTP" }));
    await register();
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(new Set(keys).size).toBe(2);
  });

  it.each([
    [410, "AUTH_005_OTP_EXPIRED"],
    [409, "TXN_005_TRANSACTION_NOT_PENDING"],
  ])("인증 응답이 끊긴 뒤 %s이어도 시작된 예약이면 완료로 보인다", async (status, code) => {
    await toOtp();
    post.mockRejectedValueOnce(networkError());
    await verify();
    expect(await screen.findByText(/인증 결과를 확인하지 못했습니다/)).toBeTruthy();
    serveSaved(async () => ok({ ...item, status: "ACTIVE" }));
    post.mockRejectedValueOnce(apiError(status, code));
    await verify();
    expect(await screen.findByText(/보내도록 등록했어요/)).toBeTruthy();
    expect(sent()).toHaveLength(1);
  });

  it.each([
    ["조회도 실패하면", async () => Promise.reject(networkError())],
    ["아직 처리 중이면", async () => ok({ ...item, status: "PENDING_OTP" })],
  ])("인증 결과를 모르고 %s 다시 등록 대신 예약 목록을 보게 한다", async (_, answer) => {
    await toOtp();
    post.mockRejectedValueOnce(networkError());
    await verify();
    await screen.findByText(/인증 결과를 확인하지 못했습니다/);
    serveSaved(answer);
    post.mockRejectedValueOnce(apiError(410, "AUTH_005_OTP_EXPIRED"));
    await verify();
    expect(await screen.findByText(/등록됐는지 확인하지 못했어요/)).toBeTruthy();
    expect(screen.queryByText(/등록되지 않았어요/)).toBeNull();
    expect(screen.queryByRole("button", { name: "다시 등록하기" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "예약 목록 보기" }));
    expect(router.push).toHaveBeenCalledWith("/scheduled-transfers");
  });

  it("이어 간 등록이 이미 취소됐으면 등록됐다고 하지 않고, 다시 누르면 새로 등록한다", async () => {
    await toConfirm({ amount: "11000000" });
    post.mockRejectedValueOnce(networkError());
    await register();
    await screen.findByText(/등록 결과를 확인하지 못했습니다/);
    post.mockResolvedValueOnce(ok({ ...item, status: "CANCELLED" }));
    await register();
    expect(await screen.findByText(/앞서 요청한 예약은 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText(/등록했어요/)).toBeNull();
    post.mockResolvedValueOnce(ok({ ...item, status: "PENDING_OTP" }));
    await register();
    expect(await screen.findByLabelText("인증번호")).toBeTruthy();
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys[1]).toBe(keys[0]);
    expect(keys[2]).not.toBe(keys[0]);
  });

  it("응답이 끊겨 다시 누르면 같은 멱등키를 써 예약이 두 건 생기지 않는다", async () => {
    await toConfirm();
    post.mockRejectedValueOnce(networkError());
    await register();
    expect(await screen.findByText(/등록 결과를 확인하지 못했습니다/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ ...item }));
    await register();
    await screen.findByText(/등록했어요/);
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it("보내는 동안 앞 단계로 갈 수 없고, 떠난 뒤 온 등록은 같은 멱등키로 이어 간다", async () => {
    await toConfirm();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await register();
    // 내용을 바꾸면 완료 화면이 실제 예약과 다른 금액을 보인다.
    const back = screen.getByRole("button", { name: "뒤로가기" }) as HTMLButtonElement;
    expect(back.disabled).toBe(true);
    cleanup();
    await act(async () => late.answer(ok({ ...item })));

    await toConfirm();
    expect(screen.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ ...item }));
    await register();
    await screen.findByText(/등록했어요/);
    expect(screen.getByText(/한 번만 처리했어요/)).toBeTruthy();
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it("보내다 브라우저 뒤로가기를 누르면 등록됐다고 하지 않고, 다시 보내면 같은 멱등키다", async () => {
    window.history.replaceState(null, "", "/here");
    await toConfirm();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await register();
    await act(async () => browserMoveTo("/before"));
    await act(async () => late.answer(ok({ ...item })));
    expect(screen.queryByText(/등록했어요/)).toBeNull();
    post.mockResolvedValueOnce(ok({ ...item }));
    await register();
    await screen.findByText(/등록했어요/);
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys).toHaveLength(2);
    expect(keys[0]).toBe(keys[1]);
  });

  it("이어 간 등록이 인증 대기면 만료돼도 등록되지 않았다고 단정하지 않고 같은 키를 지킨다", async () => {
    await toConfirm({ amount: "11000000" });
    post.mockRejectedValueOnce(networkError());
    await register();
    await screen.findByText(/등록 결과를 확인하지 못했습니다/);
    post.mockResolvedValueOnce(ok({ ...item, status: "PENDING_OTP" }));
    // 인증 제한 시간이 이미 지난 것으로 만든다.
    const now = jest.spyOn(Date, "now").mockReturnValue(Date.now() - 10 * 60_000);
    await register();
    // 응답을 받아 만료 시각을 정한 뒤에 시계를 되돌린다. 먼저 되돌리면 아직 만료되지 않은 인증이 된다.
    await screen.findByText("인증번호를 입력해주세요");
    now.mockRestore();
    // 남은 시간은 1초마다 다시 센다.
    expect(
      await screen.findByText(/등록됐는지 확인하지 못했어요/, {}, { timeout: 3000 }),
    ).toBeTruthy();
    await userEvent.click(screen.getByRole("button", { name: "예약 목록 보기" }));
    expect(router.push).toHaveBeenCalledWith("/scheduled-transfers");

    cleanup();
    await toConfirm({ amount: "11000000" });
    post.mockResolvedValueOnce(ok({ ...item, status: "ACTIVE" }));
    await register();
    await screen.findByText(/등록했어요/);
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys).toHaveLength(3);
    expect(new Set(keys).size).toBe(1);
  });

  it("보내는 중과 결과를 모르는 동안 메모를 고칠 수 없고, 거절 뒤에는 고칠 수 있다", async () => {
    const memo = () => screen.getByLabelText("받는 사람에게 보일 메모") as HTMLInputElement;
    await toConfirm();
    await userEvent.type(memo(), "월세");
    post.mockRejectedValueOnce(apiError(409, "ACC_009_ACCOUNT_STATUS_INVALID"));
    await register();
    await screen.findByText(/정지 또는 해지된 계좌/);
    expect(memo().disabled).toBe(false);

    let fail: (error: unknown) => void = () => {};
    post.mockReturnValueOnce(new Promise((_, reject) => (fail = reject)));
    await register();
    expect(memo().disabled).toBe(true);
    await act(async () => fail(networkError()));
    await screen.findByText(/등록 결과를 확인하지 못했습니다/);
    expect(memo().disabled).toBe(true);
    post.mockResolvedValueOnce(ok({ ...item }));
    await register();
    await screen.findByText(/등록했어요/);
    const keys = sent().map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(keys[2]).toBe(keys[1]);
  });

  it("20건을 넘으면 이유를 보인다", async () => {
    await toConfirm();
    post.mockRejectedValueOnce(apiError(409, "SCH_001_LIMIT_EXCEEDED"));
    await register();
    expect(await screen.findByText(/20건까지/)).toBeTruthy();
    expect(screen.queryByText(/등록했어요/)).toBeNull();
  });
});

describe("목록·상세·취소", () => {
  it("다음 실행일과 지난 실패 이유를 보인다", async () => {
    get.mockResolvedValue(page([item]));
    renderWithClient(<ListPage />);
    expect(await screen.findByText("이서연님에게 50,000원")).toBeTruthy();
    expect(screen.getByText("다음 실행일 2027년 2월 28일")).toBeTruthy();
    expect(screen.getByText(/2027년 1월 31일 실패 · 잔액이 부족했어요/)).toBeTruthy();
    expect(screen.getByText("매달 31일 (없는 달은 말일)")).toBeTruthy();
  });

  it("인증을 마치지 않은 예약은 등록된 것처럼 보이지 않는다", async () => {
    get.mockResolvedValue(page([{ ...item, status: "PENDING_OTP", lastRun: null }]));
    renderWithClient(<ListPage />);
    expect(await screen.findByText(/아직 등록되지 않았어요/)).toBeTruthy();
    expect(screen.queryByText(/다음 실행일/)).toBeNull();
  });

  it("실패를 빈 목록으로 보이지 않는다", async () => {
    get.mockRejectedValue(new Error("down"));
    renderWithClient(<ListPage />);
    expect(await screen.findByText("예약·자동이체를 불러오지 못했습니다.")).toBeTruthy();
    expect(screen.queryByText("등록한 예약·자동이체가 없어요.")).toBeNull();
  });

  function serveDetail(detail: object) {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/runs") ? page([item.lastRun]) : ok(detail),
    );
  }

  it("한 번 더 묻고 취소한 뒤 서버의 상태를 다시 보인다", async () => {
    serveDetail(item);
    renderWithClient(<DetailPage />);
    await userEvent.click(await screen.findByRole("button", { name: "예약 취소하기" }));
    expect(post).not.toHaveBeenCalled();
    serveDetail({ ...item, status: "CANCELLED", nextDueDate: null });
    post.mockResolvedValueOnce(ok({}));
    await userEvent.click(screen.getByRole("button", { name: "취소할게요" }));
    expect(post).toHaveBeenCalledWith("/scheduled-transfers/9/cancel");
    expect(await screen.findByText("취소됨")).toBeTruthy();
    await waitFor(() => expect(screen.queryByRole("button", { name: "예약 취소하기" })).toBeNull());
    // 예정일과 실제 시도 시각을 모두 보인다.
    expect(screen.getByText("2027년 1월 31일 예정")).toBeTruthy();
    expect(screen.getByText(/마지막 시도/)).toBeTruthy();
  });

  it("먼저 실행이 끝나 취소가 거절되면 이유와 바뀐 상태를 보인다", async () => {
    serveDetail(item);
    renderWithClient(<DetailPage />);
    await userEvent.click(await screen.findByRole("button", { name: "예약 취소하기" }));
    serveDetail({ ...item, status: "COMPLETED", nextDueDate: null });
    post.mockRejectedValueOnce(apiError(409, "TXN_005_TRANSACTION_NOT_PENDING"));
    await userEvent.click(screen.getByRole("button", { name: "취소할게요" }));
    expect(await screen.findByText("이미 완료되었거나 취소된 거래입니다.")).toBeTruthy();
    expect(await screen.findByText("완료")).toBeTruthy();
  });

  it("없는 예약과 불러오기 실패를 구분한다", async () => {
    get.mockRejectedValue(apiError(404, "COMMON_004_NOT_FOUND"));
    const { unmount } = renderWithClient(<DetailPage />);
    expect(await screen.findByText("예약·자동이체를 찾을 수 없습니다.")).toBeTruthy();
    unmount();
    get.mockRejectedValue(apiError(500, "COMMON_006_INTERNAL_ERROR"));
    renderWithClient(<DetailPage />);
    expect(await screen.findByText("예약·자동이체를 불러오지 못했습니다.")).toBeTruthy();
  });
});
