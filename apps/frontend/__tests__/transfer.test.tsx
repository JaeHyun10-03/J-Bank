import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, cleanup, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactElement } from "react";
import DepositPage from "@/app/accounts/[accountId]/deposit/page";
import CashPage from "@/app/accounts/[accountId]/withdraw/page";
import PullMoneyPage from "@/app/accounts/[accountId]/pull/page";
import AccountClosePage from "@/app/accounts/[accountId]/close/page";
import TransactionsPage from "@/app/accounts/[accountId]/transactions/page";
import TransferConfirmPage from "@/app/accounts/[accountId]/transfer/confirm/page";
import TransferOtpPage from "@/app/accounts/[accountId]/transfer/otp/page";
import TransferInputPage from "@/app/accounts/[accountId]/transfer/page";
import MenuPage from "@/app/menu/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { clearUnresolved } from "@/lib/money-request";
import {
  apiError,
  browserMoveTo,
  fakeAccount,
  lateResponse,
  networkError,
  ok,
} from "@/lib/test-support";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
const mockParams = { accountId: "1" };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => mockParams,
}));
// next/jest는 import만 별칭을 풀어 주므로 jest.mock에는 상대 경로를 쓴다.
jest.mock("../lib/api-client", () => ({
  apiClient: { get: jest.fn(), post: jest.fn(), delete: jest.fn() },
}));

const get = apiClient.get as jest.Mock;
const post = apiClient.post as jest.Mock;
const remove = apiClient.delete as jest.Mock;

function show(page: ReactElement) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<QueryClientProvider client={client}>{page}</QueryClientProvider>);
}

function fillTransfer() {
  useTransferWizardStore.getState().setInput({
    accountId: "1",
    recipientName: "이영희",
    fromAccountNumber: "110-000001-4",
    toAccountNumber: "110-000002-1",
    amount: 11_000_000,
    memo: "",
  });
}

const sentKeys = () =>
  post.mock.calls
    .map(([, , config]) => config?.headers?.["Idempotency-Key"])
    .filter((key) => key !== undefined);

beforeEach(() => {
  jest.resetAllMocks();
  mockParams.accountId = "1";
  window.history.replaceState(null, "", "/here");
  clearUnresolved();
  useTransferWizardStore.getState().reset();
  useAuthStore.setState({ customerId: "1" });
  get.mockImplementation(async (url: string) => {
    if (url.endsWith("/balance")) return { data: { data: { availableBalance: "50000" } } };
    if (url.endsWith("/accounts")) return { data: { data: { content: [] } } };
    return { data: { data: { accountId: "1", accountNumber: "110-000001-4" } } };
  });
});

describe("송금 입력", () => {
  it("휴대폰번호 송금과 가짜 연락처가 없다", async () => {
    show(<TransferInputPage />);
    expect(await screen.findByLabelText("받는 계좌번호")).toBeTruthy();
    expect(screen.queryByText("휴대폰번호")).toBeNull();
    expect(screen.queryByText(/010-/)).toBeNull();
    expect(screen.queryByText("모든 연락처")).toBeNull();
  });

  it("계좌번호와 금액을 넣으면 확인 화면으로 넘어간다", async () => {
    const user = userEvent.setup();
    post.mockResolvedValue({ data: { data: { recipientName: "이영희" } } });
    show(<TransferInputPage />);
    await user.type(await screen.findByLabelText("받는 계좌번호"), "1100000021");
    // 예금주를 확인하기 전에는 넘어갈 수 없다.
    expect(await screen.findByText("이영희")).toBeTruthy();
    expect(post).toHaveBeenCalledWith("/transfers/recipient-lookups", {
      accountNumber: "110-000002-1",
    });
    await user.click(screen.getByRole("button", { name: "다음" }));
    await screen.findByText(/50,000/);
    await user.click(screen.getByRole("button", { name: "+1만" }));
    await user.click(screen.getByRole("button", { name: "다음" }));

    expect(router.push).toHaveBeenCalledWith("/accounts/1/transfer/confirm");
    expect(useTransferWizardStore.getState()).toMatchObject({
      fromAccountNumber: "110-000001-4",
      toAccountNumber: "110-000002-1",
      recipientName: "이영희",
      amount: 10_000,
    });
  });
});

describe("받는 계좌의 예금주", () => {
  const input = () => screen.findByLabelText("받는 계좌번호");
  const next = () => screen.getByRole("button", { name: "다음" }) as HTMLButtonElement;

  it("늦게 온 이전 조회 응답이 새 계좌의 이름을 덮지 않는다", async () => {
    let answerFirst: (value: unknown) => void = () => {};
    post.mockImplementation((_url: string, { accountNumber }: { accountNumber: string }) =>
      accountNumber === "110-000002-1"
        ? new Promise((resolve) => (answerFirst = resolve))
        : Promise.resolve(ok({ recipientName: "박지훈" })),
    );
    show(<TransferInputPage />);
    await userEvent.type(await input(), "1100000021");
    expect(next().disabled).toBe(true);
    await userEvent.clear(await input());
    await userEvent.type(await input(), "1100000039");
    expect(await screen.findByText("박지훈")).toBeTruthy();

    await act(async () => answerFirst(ok({ recipientName: "이서연" })));
    expect(screen.queryByText("이서연")).toBeNull();
    expect(screen.getByText("박지훈")).toBeTruthy();
  });

  it.each([
    [404, "TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND", /계좌번호를 다시 확인/, false],
    [409, "TXN_004_COUNTERPARTY_ACCOUNT_INVALID", /상대 계좌를 이용할 수 없습니다/, false],
    [429, "COMMON_010_TOO_MANY_REQUESTS", /잠시 후 다시/, true],
    [503, "COMMON_011_SERVICE_UNAVAILABLE", /잠시 후 다시/, true],
  ])("조회가 %s로 실패하면 넘어갈 수 없다", async (status, code, message, retryable) => {
    post.mockRejectedValue(apiError(status, code));
    show(<TransferInputPage />);
    await userEvent.type(await input(), "1100000021");
    expect(await screen.findByText(message)).toBeTruthy();
    expect(next().disabled).toBe(true);
    expect(!!screen.queryByRole("button", { name: "예금주 다시 확인하기" })).toBe(retryable);
    // 스스로 다시 시도해 조회 횟수를 쓰지 않는다.
    expect(post).toHaveBeenCalledTimes(1);
  });

  it("출금 계좌와 같은 번호는 조회하지 않고 막는다", async () => {
    show(<TransferInputPage />);
    await userEvent.type(await input(), "1100000014");
    expect(screen.getByText(/동일한 계좌/)).toBeTruthy();
    expect(next().disabled).toBe(true);
    expect(post).not.toHaveBeenCalled();
  });

  it("최근 보낸 계좌를 고르면 번호를 채우고 예금주를 다시 조회한다", async () => {
    get.mockImplementation(async (url: string) => {
      if (url === "/transfers/recent-recipients") {
        return ok([{ recipientName: "이서연", accountNumber: "110-000002-1" }]);
      }
      if (url.endsWith("/balance")) return ok({ availableBalance: "50000" });
      if (url.endsWith("/accounts")) return ok({ content: [fakeAccount(1)] });
      return ok({ accountId: "1", accountNumber: "110-000001-4" });
    });
    // 그 사이 해지됐다면 최근 목록의 이름만 믿고 넘어가면 안 된다.
    post.mockRejectedValue(apiError(409, "TXN_004_COUNTERPARTY_ACCOUNT_INVALID"));
    show(<TransferInputPage />);
    await userEvent.click(await screen.findByRole("button", { name: /^최근 보낸 계좌/ }));
    expect(((await input()) as HTMLInputElement).value).toBe("110-000002-1");
    expect(await screen.findByText(/상대 계좌를 이용할 수 없습니다/)).toBeTruthy();
    expect(next().disabled).toBe(true);
  });
});

describe("송금 확인", () => {
  it("이름·계좌번호·출금 계좌·메모를 보여주고, 완료되면 받는 사람과 잔액을 보인다", async () => {
    fillTransfer();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED", fromAccountBalanceAfter: "39000.00" }));
    show(<TransferConfirmPage />);
    expect(screen.getByRole("heading", { level: 1 }).textContent).toBe(
      "이영희님에게11,000,000원을 보낼까요?",
    );
    expect(screen.getByText("110-000002-1")).toBeTruthy();
    expect(screen.getByText("110-000001-4")).toBeTruthy();
    await userEvent.type(screen.getByLabelText("받는 사람에게 보일 메모"), "점심");
    await userEvent.dblClick(screen.getByRole("button", { name: "보내기" }));

    expect(await screen.findByText(/보냈어요/)).toBeTruthy();
    expect(screen.getByText("39,000원")).toBeTruthy();
    expect(post).toHaveBeenCalledTimes(1);
    expect(post.mock.calls[0][1]).toMatchObject({ memo: "점심" });
  });

  it("응답이 끊기면 실패로 단정하지 않고, 다시 눌러도 같은 멱등키를 쓴다", async () => {
    fillTransfer();
    post.mockRejectedValueOnce(networkError());
    show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    expect(await screen.findByText(/처리 결과를 확인하지 못했습니다/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    // 새로 한 번 더 보낸 것으로 오해하지 않게 한다.
    expect(screen.getByText(/한 번만 처리했어요/)).toBeTruthy();
    const [first, second] = post.mock.calls.map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(first).toBeTruthy();
    expect(second).toBe(first);
  });

  it("응답이 끊긴 뒤 화면을 나갔다 와도 같은 내용이면 같은 멱등키로 이어 간다", async () => {
    fillTransfer();
    post.mockRejectedValueOnce(networkError());
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    left.unmount();

    const again = show(<TransferConfirmPage />);
    expect(screen.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
    // 429는 앞서 끊긴 이체가 처리됐는지 알려주지 않으므로 그 뒤에도 키를 버리지 않는다.
    post.mockRejectedValueOnce(apiError(429, "COMMON_010_TOO_MANY_REQUESTS"));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/요청이 많습니다/);
    again.unmount();
    show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(new Set(sentKeys()).size).toBe(1);

    // 결과를 받은 뒤의 같은 이체는 새 이체다.
    cleanup();
    fillTransfer();
    show(<TransferConfirmPage />);
    expect(screen.queryByText(/앞서 결과를 확인하지 못한/)).toBeNull();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(new Set(sentKeys()).size).toBe(2);
  });

  it("응답을 기다리는 동안 나갔다 와도 같은 멱등키를 쓴다", async () => {
    fillTransfer();
    post.mockReturnValueOnce(new Promise(() => {}));
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    left.unmount();
    show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("화면을 떠난 뒤 성공이 와도 고객은 못 봤으므로 같은 멱등키로 이어 간다", async () => {
    fillTransfer();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    left.unmount();
    await act(async () => late.answer(ok({ status: "COMPLETED" })));
    // 입력값도 늦은 응답이 비우지 않는다.
    expect(useTransferWizardStore.getState().amount).toBe(11_000_000);

    show(<TransferConfirmPage />);
    expect(screen.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("떠난 뒤 온 인증 대기 응답이 새로 입력한 이체에 섞이지 않는다", async () => {
    fillTransfer();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    // 이동이 끝나 화면이 사라지기 전이라도 뒤로가기를 눌렀으면 떠난 것이다.
    await userEvent.click(screen.getByRole("button", { name: "뒤로가기" }));
    useTransferWizardStore.getState().setInput({
      accountId: "1",
      recipientName: "박지훈",
      fromAccountNumber: "110-000001-4",
      toAccountNumber: "110-000003-9",
      amount: 12_000_000,
      memo: "",
    });
    await act(async () =>
      late.answer(ok({ status: "PENDING_OTP", transactionId: "21", demoOtpCode: "482910" })),
    );
    left.unmount();
    expect(router.replace).not.toHaveBeenCalled();
    expect(useTransferWizardStore.getState()).toMatchObject({
      recipientName: "박지훈",
      transactionId: "",
      demoOtpCode: "",
    });
  });

  it("로그아웃한 뒤 온 응답이 이체 정보와 번호를 다시 남기지 않는다", async () => {
    fillTransfer();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    left.unmount();
    show(<MenuPage />);
    await userEvent.click(screen.getByText("로그아웃"));
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/login"));
    await act(async () =>
      late.answer(ok({ status: "PENDING_OTP", transactionId: "21", demoOtpCode: "482910" })),
    );
    expect(useTransferWizardStore.getState()).toMatchObject({
      recipientName: "",
      transactionId: "",
      demoOtpCode: "",
    });
  });

  it("서버 오류(500)는 거절로 단정하지 않고 같은 멱등키를 지킨다", async () => {
    fillTransfer();
    post.mockRejectedValueOnce(apiError(500, "COMMON_006_INTERNAL_ERROR"));
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    left.unmount();
    show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("이어 간 이체가 이미 취소됐으면 보냈다고 하지 않고, 다시 누르면 새로 보낸다", async () => {
    fillTransfer();
    post.mockRejectedValueOnce(networkError());
    show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    post.mockResolvedValueOnce(ok({ status: "CANCELLED", transactionId: "21" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    expect(await screen.findByText(/앞서 요청한 이체는 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText(/보냈어요/)).toBeNull();

    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    expect(await screen.findByText(/보냈어요/)).toBeTruthy();
    const [first, second, third] = sentKeys();
    expect(second).toBe(first);
    expect(third).not.toBe(first);
  });

  it("로그아웃하면 결과를 모르는 요청도 잊는다", async () => {
    fillTransfer();
    post.mockRejectedValueOnce(networkError());
    const left = show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    left.unmount();
    const menu = show(<MenuPage />);
    await userEvent.click(screen.getByText("로그아웃"));
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/login"));
    menu.unmount();
    fillTransfer();
    show(<TransferConfirmPage />);
    expect(screen.queryByText(/앞서 결과를 확인하지 못한/)).toBeNull();
  });

  it.each([
    ["끊긴 뒤", async () => Promise.reject(networkError())],
    ["떠난 뒤 성공이 와도", null],
  ])("출금도 %s 나갔다 오면 같은 멱등키로 이어 간다", async (_, failure) => {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/balance")
        ? ok({ availableBalance: "50000" })
        : ok({ accountId: "1", accountNumber: "110-000001-4" }),
    );
    async function withdraw() {
      const view = show(<CashPage />);
      await screen.findByText(/50,000/);
      await userEvent.click(screen.getByRole("button", { name: "5" }));
      await userEvent.click(screen.getByRole("button", { name: "다음" }));
      await userEvent.click(screen.getByRole("button", { name: "출금하기" }));
      return view;
    }
    const late = lateResponse();
    post.mockImplementationOnce(failure ?? (() => late.promise));
    const left = await withdraw();
    if (failure) {
      await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    } else {
      // 보내는 동안 앞 단계로 가 금액을 바꾸면 완료 화면에 틀린 금액이 나온다.
      const back = screen.getByRole("button", { name: "뒤로가기" }) as HTMLButtonElement;
      expect(back.disabled).toBe(true);
    }
    left.unmount();
    await act(async () => late.answer(ok({ balanceAfter: "49995" })));
    post.mockResolvedValueOnce(ok({ balanceAfter: "49995" }));
    await withdraw();
    expect(await screen.findByText(/출금됐어요/)).toBeTruthy();
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("내용을 바꾸면 새 멱등키를 쓴다", async () => {
    fillTransfer();
    post.mockRejectedValue(apiError(409, "TXN_001_INSUFFICIENT_BALANCE"));
    show(<TransferConfirmPage />);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/출금 가능 금액을 초과/);
    await userEvent.type(screen.getByLabelText("받는 사람에게 보일 메모"), "다시");
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await waitFor(() => expect(post).toHaveBeenCalledTimes(2));
    const [first, second] = post.mock.calls.map(([, , config]) => config.headers["Idempotency-Key"]);
    expect(second).not.toBe(first);
  });
});

describe("나가는 순간 온 성공", () => {
  const press = (name: string) => userEvent.click(screen.getByRole("button", { name }));
  const appBack = () => press("뒤로가기");
  const cancel = () => press("취소");
  const browserBack = async () => act(async () => browserMoveTo("/before"));

  async function cash(Page: typeof CashPage, verb: string) {
    show(<Page />);
    await waitFor(() => expect(get).toHaveBeenCalled());
    await press("5");
    await press("다음");
    return `${verb}하기`;
  }
  async function pull() {
    get.mockResolvedValue(ok({ content: [fakeAccount(1), fakeAccount(2)] }));
    show(<PullMoneyPage />);
    await userEvent.click(await screen.findByRole("button", { name: /^가져올 통장/ }));
    await userEvent.click(await screen.findByRole("button", { name: /110-000002-1/ }));
    await userEvent.click(screen.getByRole("button", { name: /^가져올 금액/ }));
    await press("5");
    await press("확인");
    return "가져오기";
  }
  async function confirm() {
    fillTransfer();
    show(<TransferConfirmPage />);
    return "보내기";
  }

  it.each([
    ["입금 취소", () => cash(DepositPage, "입금"), cancel, /입금됐어요/],
    ["입금 브라우저 뒤로가기", () => cash(DepositPage, "입금"), browserBack, /입금됐어요/],
    ["출금 취소", () => cash(CashPage, "출금"), cancel, /출금됐어요/],
    ["출금 브라우저 뒤로가기", () => cash(CashPage, "출금"), browserBack, /출금됐어요/],
    ["가져오기 뒤로가기", pull, appBack, "가져오기 완료"],
    ["가져오기 브라우저 뒤로가기", pull, browserBack, "가져오기 완료"],
    ["송금 뒤로가기", confirm, appBack, /보냈어요/],
    ["송금 브라우저 뒤로가기", confirm, browserBack, /보냈어요/],
  ])("%s: 완료로 보이지 않고, 화면이 남아 다시 보내면 같은 멱등키로 끝난다", async (_, open, leave, done) => {
    const button = await open();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await press(button);
    await leave();
    await act(async () => late.answer(ok({ status: "COMPLETED", balanceAfter: "5" })));
    expect(screen.queryByText(done)).toBeNull();
    expect(router.replace).not.toHaveBeenCalled();

    // 돌아갈 기록이 없어 화면이 그대로 남은 경우다. 버튼이 잠기지 않고 이번 결과는 보인다.
    expect(await screen.findByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED", balanceAfter: "5" }));
    await press(button);
    expect(await screen.findByText(done)).toBeTruthy();
    expect(screen.getByText(/한 번만 처리했어요/)).toBeTruthy();
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("뒤로 갔다 바로 앞으로 오면 결과를 그대로 보인다", async () => {
    await confirm();
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await press("보내기");
    await browserBack();
    await act(async () => browserMoveTo("/here"));
    await act(async () => late.answer(ok({ status: "COMPLETED" })));
    expect(await screen.findByText(/보냈어요/)).toBeTruthy();
  });

  it("인증 화면의 브라우저 뒤로가기도 완료로 보이지 않고 키를 남긴다", async () => {
    fillTransfer();
    const first = show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "PENDING_OTP", transactionId: "21" }));
    await press("보내기");
    await waitFor(() => expect(router.replace).toHaveBeenCalled());
    first.unmount();
    show(<TransferOtpPage />);
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await userEvent.type(await screen.findByLabelText("인증번호"), "482910");
    await press("확인");
    await browserBack();
    await act(async () => late.answer(ok({ status: "COMPLETED" })));
    expect(screen.queryByText(/보냈어요/)).toBeNull();
    cleanup();
    show(<TransferConfirmPage />);
    expect(screen.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
  });
});

describe("메모", () => {
  const memo = () => screen.getByLabelText("받는 사람에게 보일 메모") as HTMLInputElement;
  const send = () => userEvent.click(screen.getByRole("button", { name: "보내기" }));

  it("보내는 중과 결과를 모르는 동안 고칠 수 없다", async () => {
    fillTransfer();
    show(<TransferConfirmPage />);
    await userEvent.type(memo(), "점심");
    let fail: (error: unknown) => void = () => {};
    post.mockReturnValueOnce(new Promise((_, reject) => (fail = reject)));
    await send();
    expect(memo().disabled).toBe(true);
    await act(async () => fail(networkError()));
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    expect(memo().disabled).toBe(true);

    // 429는 앞 요청의 결과를 알려주지 않으므로 계속 잠근다.
    post.mockRejectedValueOnce(apiError(429, "COMMON_010_TOO_MANY_REQUESTS"));
    await send();
    await screen.findByText(/요청이 많습니다/);
    expect(memo().disabled).toBe(true);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await send();
    await screen.findByText(/보냈어요/);
    expect(sentKeys()).toHaveLength(3);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("서버가 이유를 알려 준 거절 뒤에는 고칠 수 있다", async () => {
    fillTransfer();
    show(<TransferConfirmPage />);
    post.mockRejectedValueOnce(apiError(409, "TXN_001_INSUFFICIENT_BALANCE"));
    await send();
    await screen.findByText(/출금 가능 금액을 초과/);
    expect(memo().disabled).toBe(false);
  });

  it("입력하는 도중에 앞 요청의 메모와 같아져도 잠기지 않는다", async () => {
    fillTransfer();
    const first = show(<TransferConfirmPage />);
    await userEvent.type(memo(), "점심");
    post.mockRejectedValueOnce(networkError());
    await send();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    first.unmount();
    fillTransfer();
    show(<TransferConfirmPage />);
    await userEvent.type(memo(), "점심값");
    expect(memo().value).toBe("점심값");
  });

  it("인증 전에 뒤로 가면 받는 사람·금액·메모를 되살린다", async () => {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/balance")
        ? ok({ availableBalance: "50000000" })
        : ok({ accountId: "1", accountNumber: "110-000001-4" }),
    );
    fillTransfer();
    const first = show(<TransferConfirmPage />);
    await userEvent.type(memo(), "점심");
    await userEvent.click(screen.getByRole("button", { name: "뒤로가기" }));
    first.unmount();
    show(<TransferInputPage />);
    await userEvent.click(await screen.findByRole("button", { name: "다음" }));
    expect(useTransferWizardStore.getState()).toMatchObject({
      toAccountNumber: "110-000002-1",
      amount: 11_000_000,
      memo: "점심",
    });
  });
});

describe("가져오기", () => {
  async function pull() {
    get.mockResolvedValue(ok({ content: [fakeAccount(1), fakeAccount(2)] }));
    const view = show(<PullMoneyPage />);
    await userEvent.click(await screen.findByRole("button", { name: /^가져올 통장/ }));
    await userEvent.click(await screen.findByRole("button", { name: /110-000002-1/ }));
    await userEvent.click(screen.getByRole("button", { name: /^가져올 금액/ }));
    await userEvent.click(screen.getByRole("button", { name: "5" }));
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    await userEvent.click(screen.getByRole("button", { name: "가져오기" }));
    return view;
  }

  it("떠난 뒤 성공이 와도 같은 멱등키로 이어 간다", async () => {
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    const left = await pull();
    left.unmount();
    await act(async () => late.answer(ok({ status: "COMPLETED" })));
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await pull();
    expect(await screen.findByText("가져오기 완료")).toBeTruthy();
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("이어 간 가져오기가 취소돼 있으면 완료로 보이지 않는다", async () => {
    post.mockResolvedValueOnce(ok({ status: "CANCELLED", transactionId: "21" }));
    await pull();
    expect(await screen.findByText(/앞서 요청한 이체는 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText("가져오기 완료")).toBeNull();
  });

  async function pullPending() {
    post.mockResolvedValueOnce(ok({ status: "PENDING_OTP", transactionId: "21" }));
    const form = await pull();
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/accounts/1/transfer/otp"));
    form.unmount();
    router.replace.mockClear();
    return show(<TransferOtpPage />);
  }

  it.each([
    ["떠나려던 순간 성공이 온", "late"],
    ["응답이 끊긴", "lost"],
  ])("전액을 가져오다 %s 뒤 잔액이 줄어도 같은 키로 결과를 확인한다", async (_, how) => {
    const all = (balance: string) =>
      get.mockResolvedValue(ok({ content: [fakeAccount(1), fakeAccount(2, "ACTIVE", balance)] }));
    all("5.00");
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <PullMoneyPage />
      </QueryClientProvider>,
    );
    const press = (name: string | RegExp) => userEvent.click(screen.getByRole("button", { name }));
    await userEvent.click(await screen.findByRole("button", { name: /^가져올 통장/ }));
    await userEvent.click(await screen.findByRole("button", { name: /110-000002-1/ }));
    await press(/^가져올 금액/);
    await press("5");
    await press("확인");

    const late = lateResponse();
    post.mockImplementationOnce(() => (how === "late" ? late.promise : Promise.reject(networkError())));
    await press("가져오기");
    all("0.00");
    if (how === "late") {
      await press("뒤로가기");
      await act(async () => late.answer(ok({ status: "COMPLETED" })));
      expect(await screen.findByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
    } else {
      await screen.findByText(/처리 결과를 확인하지 못했습니다/);
      // 창으로 돌아오면 목록을 다시 받는다.
      await act(async () => void (await client.refetchQueries()));
    }
    await screen.findByText(/110-000002-1 · 0원/);
    expect(screen.queryByText(/초과했습니다/)).toBeNull();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await press("가져오기");
    await screen.findByText("가져오기 완료");
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("결과를 모르는 요청이 없으면 고른 뒤 줄어든 잔액을 넘을 수 없다", async () => {
    post.mockRejectedValueOnce(apiError(409, "TXN_001_INSUFFICIENT_BALANCE"));
    get.mockResolvedValue(ok({ content: [fakeAccount(1), fakeAccount(2)] }));
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    render(
      <QueryClientProvider client={client}>
        <PullMoneyPage />
      </QueryClientProvider>,
    );
    await userEvent.click(await screen.findByRole("button", { name: /^가져올 통장/ }));
    await userEvent.click(await screen.findByRole("button", { name: /110-000002-1/ }));
    await userEvent.click(screen.getByRole("button", { name: /^가져올 금액/ }));
    await userEvent.click(screen.getByRole("button", { name: "5" }));
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    await userEvent.click(screen.getByRole("button", { name: "가져오기" }));
    await screen.findByText(/출금 가능 금액을 초과/);
    get.mockResolvedValue(ok({ content: [fakeAccount(1), fakeAccount(2, "ACTIVE", "0.00")] }));
    await act(async () => void (await client.refetchQueries()));
    expect(await screen.findByText(/가져올 수 있는 금액을 초과했습니다/)).toBeTruthy();
    const button = screen.getByRole("button", { name: "가져오기" }) as HTMLButtonElement;
    expect(button.disabled).toBe(true);
  });

  it.each(["1", "2"])("인증 화면에서 나온 뒤 계좌 %s의 송금은 받는 사람부터 고른다", async (id) => {
    const otp = await pullPending();
    await userEvent.click(screen.getByRole("button", { name: "뒤로가기" }));
    otp.unmount();
    mockParams.accountId = id;
    get.mockImplementation(async (url: string) =>
      url.endsWith("/balance")
        ? ok({ availableBalance: "50000000" })
        : ok({ accountId: id, accountNumber: `110-00000${id}-1` }),
    );
    show(<TransferInputPage />);
    expect(((await screen.findByLabelText("받는 계좌번호")) as HTMLInputElement).value).toBe("");
  });

  it("인증이 만료되면 가져오기로 돌아가고 송금 화면을 거치지 않는다", async () => {
    await pullPending();
    post.mockRejectedValueOnce(apiError(410, "AUTH_005_OTP_EXPIRED"));
    await userEvent.type(await screen.findByLabelText("인증번호"), "482910");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    await userEvent.click(await screen.findByRole("button", { name: "이체 다시 시도하기" }));
    expect(router.replace.mock.calls).toEqual([["/accounts/1/pull"]]);
  });

  it("이어 간 가져오기가 인증 대기면 취소라 단정하지 않고 같은 키를 지킨다", async () => {
    post.mockRejectedValueOnce(networkError());
    const lost = await pull();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    lost.unmount();
    const otp = await pullPending();
    act(() =>
      useTransferWizardStore.setState({ otpExpiresAt: new Date(Date.now() - 1).toISOString() }),
    );
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
    otp.unmount();
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await pull();
    await screen.findByText("가져오기 완료");
    expect(sentKeys()).toHaveLength(3);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("고액이면 인증 화면으로 가고, 결과를 모를 때는 돈이 나간 계좌의 내역을 보인다", async () => {
    post.mockResolvedValueOnce(ok({ status: "PENDING_OTP", transactionId: "21" }));
    const form = await pull();
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/accounts/1/transfer/otp"));
    form.unmount();
    show(<TransferOtpPage />);
    post.mockRejectedValueOnce(apiError(409, "TXN_005_TRANSACTION_NOT_PENDING"));
    await userEvent.type(await screen.findByLabelText("인증번호"), "482910");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    await userEvent.click(await screen.findByRole("button", { name: "거래내역 확인하기" }));
    expect(router.replace).toHaveBeenLastCalledWith("/accounts/2/transactions");
  });
});

describe("고액 이체 인증번호", () => {
  async function sendPending(extra: object, memo = "") {
    fillTransfer();
    post.mockResolvedValueOnce({
      data: { data: { status: "PENDING_OTP", transactionId: "21", ...extra } },
    });
    const confirm = show(<TransferConfirmPage />);
    if (memo) await userEvent.type(screen.getByLabelText("받는 사람에게 보일 메모"), memo);
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/accounts/1/transfer/otp"));
    confirm.unmount();
    show(<TransferOtpPage />);
  }

  it("응답에 번호가 있으면 실제 문자가 아니라는 안내와 함께 보여준다", async () => {
    await sendPending({ demoOtpCode: "482910" });
    expect(await screen.findByText("데모용 인증번호 482910")).toBeTruthy();
    expect(screen.getByText(/실제 문자는 보내지 않습니다/)).toBeTruthy();

    // 대신 입력해 주지는 않는다. 사용자가 직접 넣어야 한다.
    expect((screen.getByLabelText("인증번호") as HTMLInputElement).value).toBe("");
    post.mockResolvedValueOnce({ data: { data: { status: "COMPLETED" } } });
    await userEvent.type(screen.getByLabelText("인증번호"), "482910");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(post).toHaveBeenLastCalledWith("/transfers/21/otp-verifications", { otpCode: "482910" });
    expect(await screen.findByText(/보냈어요/)).toBeTruthy();
  });

  it("응답에 번호가 없으면 앞선 이체의 번호도 보여주지 않는다", async () => {
    useTransferWizardStore.getState().setPendingOtp({
      transactionId: "20",
      otpExpiresAt: new Date(Date.now() + 60_000).toISOString(),
      demoOtpCode: "111111",
      sent: { payload: "", key: "" },
      sourceAccountId: "1",
    });
    await sendPending({});
    expect(await screen.findByText("인증번호를 입력해주세요")).toBeTruthy();
    expect(screen.queryByText(/데모용 인증번호/)).toBeNull();
    expect(screen.queryByText(/111111/)).toBeNull();
  });

  it("번호가 틀리면 안내하고 완료로 보이지 않는다", async () => {
    await sendPending({ demoOtpCode: "482910" });
    await screen.findByText("데모용 인증번호 482910");
    post.mockRejectedValueOnce(apiError(400, "AUTH_004_OTP_MISMATCH"));
    await userEvent.type(screen.getByLabelText("인증번호"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(await screen.findByText("인증번호가 일치하지 않습니다.")).toBeTruthy();
    expect(screen.queryByText(/보냈어요/)).toBeNull();
  });

  const verify = async (code = "482910") => {
    await userEvent.type(await screen.findByLabelText("인증번호"), code);
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
  };

  it("인증이 만료되면 취소를 알리고 다시 시작하게 한다", async () => {
    await sendPending({});
    post.mockRejectedValueOnce(apiError(410, "AUTH_005_OTP_EXPIRED"));
    await verify();
    expect(await screen.findByText(/돈은 빠져나가지 않았어요/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "이체 다시 시도하기" })).toBeTruthy();
  });

  it.each([
    [409, "TXN_005_TRANSACTION_NOT_PENDING"],
    [410, "AUTH_005_OTP_EXPIRED"],
  ])("인증 응답이 끊긴 뒤 %s이면 취소라 단정하지 않고 내역을 보게 한다", async (status, code) => {
    await sendPending({});
    post.mockRejectedValueOnce(networkError());
    await verify();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    post.mockRejectedValueOnce(apiError(status, code));
    await verify();
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText(/빠져나가지 않았어요/)).toBeNull();
    expect(screen.queryByRole("button", { name: "이체 다시 시도하기" })).toBeNull();
    await userEvent.click(screen.getByRole("button", { name: "거래내역 확인하기" }));
    expect(router.replace).toHaveBeenLastCalledWith("/accounts/1/transactions");
  });

  it.each([
    ["ACC_009_ACCOUNT_STATUS_INVALID", /보내는 계좌를 지금 쓸 수 없어 이체가 취소됐어요/, false],
    ["ACC_009_ACCOUNT_STATUS_INVALID", /보내는 계좌를 지금 쓸 수 없어 이체가 취소됐어요/, true],
    ["TXN_004_COUNTERPARTY_ACCOUNT_INVALID", /받는 계좌로 지금 보낼 수 없어 이체가 취소됐어요/, false],
    ["TXN_004_COUNTERPARTY_ACCOUNT_INVALID", /받는 계좌로 지금 보낼 수 없어 이체가 취소됐어요/, true],
  ])("계좌가 막혀 %s이면 취소됐다고 알리고 입력을 끝낸다(%#)", async (code, message, lostBefore) => {
    await sendPending({});
    if (lostBefore) {
      // 앞 요청의 응답이 끊겼어도 이 코드는 아직 보내지 않은 이체에만 온다.
      post.mockRejectedValueOnce(networkError());
      await verify();
      await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    }
    post.mockRejectedValueOnce(apiError(409, code));
    await verify();
    const notice = await screen.findByText(message);
    expect(notice.textContent).not.toMatch(/정지|휴면/);
    expect((screen.getByLabelText("인증번호") as HTMLInputElement).disabled).toBe(true);
    expect(screen.queryByRole("button", { name: "확인" })).toBeNull();
    expect(screen.getByRole("button", { name: "이체 다시 시도하기" })).toBeTruthy();
  });

  it("인증 응답이 끊긴 채 시간이 다 돼도 취소라 단정하지 않는다", async () => {
    await sendPending({});
    post.mockRejectedValueOnce(networkError());
    await verify();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    act(() =>
      useTransferWizardStore.setState({ otpExpiresAt: new Date(Date.now() - 1).toISOString() }),
    );
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText(/빠져나가지 않았어요/)).toBeNull();
  });

  const expireNow = () =>
    act(() =>
      useTransferWizardStore.setState({ otpExpiresAt: new Date(Date.now() - 1).toISOString() }),
    );

  it("인증을 기다리다 나갔다 와서 시간이 다 돼도 취소라 단정하지 않는다", async () => {
    await sendPending({});
    post.mockReturnValueOnce(new Promise(() => {}));
    await verify();
    cleanup();
    show(<TransferOtpPage />);
    expireNow();
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
    expect(screen.queryByText(/빠져나가지 않았어요/)).toBeNull();
  });

  it.each([
    ["시간이 다 되면", null],
    ["만료 응답이면", apiError(410, "AUTH_005_OTP_EXPIRED")],
    ["이미 끝난 이체면", apiError(409, "TXN_005_TRANSACTION_NOT_PENDING")],
  ])("인증 중 나갔다 같은 이체를 이어 가 다시 인증 대기를 받은 뒤 %s 내역을 보게 한다", async (_, error) => {
    await sendPending({});
    post.mockReturnValueOnce(new Promise(() => {}));
    await verify();
    cleanup();
    await sendPending({});
    if (error) {
      post.mockRejectedValueOnce(error);
      await verify();
    } else {
      expireNow();
    }
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
    expect(screen.getByRole("button", { name: "거래내역 확인하기" })).toBeTruthy();

    // 여기서 다시 나와 보내도 새 이체가 되지 않는다.
    cleanup();
    show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(sentKeys()).toHaveLength(3);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("앞 이체의 결과를 몰라도 다음에 보낸 다른 이체의 만료 안내는 그대로다", async () => {
    await sendPending({}, "점심");
    post.mockRejectedValueOnce(networkError());
    await verify();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    cleanup();
    await sendPending({});
    expireNow();
    expect(await screen.findByText(/돈은 빠져나가지 않았어요/)).toBeTruthy();
  });

  it("인증하던 화면을 떠난 뒤 온 완료가 새로 입력한 이체를 비우지 않고 키도 남긴다", async () => {
    await sendPending({});
    const late = lateResponse();
    post.mockReturnValueOnce(late.promise);
    await verify();
    cleanup();
    await act(async () => late.answer(ok({ status: "COMPLETED" })));
    expect(useTransferWizardStore.getState().toAccountNumber).toBe("110-000002-1");
    show(<TransferConfirmPage />);
    expect(screen.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeTruthy();
  });

  it("인증 중 서버 오류(500)가 난 뒤 만료돼도 취소라 단정하지 않는다", async () => {
    await sendPending({});
    post.mockRejectedValueOnce(apiError(500, "COMMON_006_INTERNAL_ERROR"));
    await verify();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    post.mockRejectedValueOnce(apiError(410, "AUTH_005_OTP_EXPIRED"));
    await verify();
    expect(await screen.findByText(/이미 보내졌거나 취소됐어요/)).toBeTruthy();
  });

  it.each(["", "점심"])("인증 응답이 끊긴 뒤 입력 화면부터 다시 와도 처음 키로 이어 간다(메모 '%s')", async (memo) => {
    get.mockImplementation(async (url: string) =>
      url.endsWith("/balance")
        ? ok({ availableBalance: "50000000" })
        : ok({ accountId: "1", accountNumber: "110-000001-4" }),
    );
    await sendPending({}, memo);
    post.mockRejectedValueOnce(networkError());
    await verify();
    await screen.findByText(/처리 결과를 확인하지 못했습니다/);
    cleanup();
    show(<TransferInputPage />);
    await userEvent.click(await screen.findByRole("button", { name: "다음" }));
    cleanup();
    show(<TransferConfirmPage />);
    post.mockResolvedValueOnce(ok({ status: "COMPLETED" }));
    await userEvent.click(screen.getByRole("button", { name: "보내기" }));
    await screen.findByText(/보냈어요/);
    expect(sentKeys()).toHaveLength(2);
    expect(new Set(sentKeys()).size).toBe(1);
  });

  it("로그아웃하면 이체 정보와 번호를 비운다", async () => {
    fillTransfer();
    useTransferWizardStore.getState().setPendingOtp({
      transactionId: "21",
      otpExpiresAt: new Date(Date.now() + 60_000).toISOString(),
      demoOtpCode: "482910",
      sent: { payload: "", key: "" },
      sourceAccountId: "1",
    });
    show(<MenuPage />);
    await userEvent.click(screen.getByText("로그아웃"));
    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/login"));
    expect(useTransferWizardStore.getState()).toMatchObject({ transactionId: "", demoOtpCode: "" });
  });

  it("거래 정보 없이 바로 들어오면 송금 입력으로 돌려보낸다", async () => {
    show(<TransferOtpPage />);
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/accounts/1/transfer"));
    expect(screen.queryByLabelText("인증번호")).toBeNull();
  });
});

it("거래내역에서 만기 원금과 이자를 구분해 보여준다", async () => {
  get.mockResolvedValue({
    data: {
      data: {
        content: [
          { transactionId: "2", type: "INTEREST", amount: "32000", status: "COMPLETED" },
          { transactionId: "1", type: "MATURITY_PRINCIPAL", amount: "1000000", status: "COMPLETED" },
          { transactionId: "3", type: "TERMINATED_PRINCIPAL", amount: "7000", status: "COMPLETED" },
          { transactionId: "4", type: "UNPAID_PRINCIPAL", amount: "8000", status: "COMPLETED" },
        ],
        totalPages: 1,
        page: 0,
      },
    },
  });
  show(<TransactionsPage />);
  expect(await screen.findByText(/만기 원금/)).toBeTruthy();
  expect(screen.getByText(/^이자/)).toBeTruthy();
  expect(screen.getByText("중도해지 원금")).toBeTruthy();
  expect(screen.getByText("미지급 원금")).toBeTruthy();
  expect(screen.queryByText(/_PRINCIPAL/)).toBeNull();
});

it("진행 중인 예약이체가 있어 해지가 거절되면 예약 목록으로 가는 길을 보인다", async () => {
  remove.mockRejectedValueOnce(apiError(409, "ACC_014_SCHEDULED_TRANSFER_EXISTS"));
  show(<AccountClosePage />);
  await userEvent.click(screen.getByRole("button", { name: "계좌해지" }));
  await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));
  expect(await screen.findByText(/먼저 취소해주세요/)).toBeTruthy();
  expect(screen.getByRole("link", { name: "예약·자동이체 보기" }).getAttribute("href")).toBe(
    "/scheduled-transfers",
  );
});

it("가입 중인 상품이 있어 해지가 거절되면 이유를 알리고 완료로 보이지 않는다", async () => {
  remove.mockRejectedValueOnce(apiError(409, "ACC_013_ACTIVE_CONTRACT_EXISTS"));
  show(<AccountClosePage />);
  await userEvent.click(screen.getByRole("button", { name: "계좌해지" }));
  await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));
  const reason = await screen.findByText(/가입 중인 상품이 있어 해지할 수 없습니다/);
  expect(reason.textContent).toMatch(/중도해지하거나 만기 후.*고객센터/);
  expect(screen.getByRole("link", { name: "내 가입상품 보기" }).getAttribute("href")).toBe(
    "/contracts",
  );
  expect(screen.queryByText("계좌해지 완료")).toBeNull();
});

it.each([
  ["확인", TransferConfirmPage],
  ["인증번호", TransferOtpPage],
])("%s 화면에서 취소하면 계좌 화면으로 가고 송금 입력으로 되돌아오지 않는다", async (_, Page) => {
  fillTransfer();
  useTransferWizardStore.getState().setPendingOtp({
    transactionId: "21",
    otpExpiresAt: new Date(Date.now() + 60_000).toISOString(),
    demoOtpCode: "",
    sent: { payload: "", key: "" },
    sourceAccountId: "1",
  });
  show(<Page />);
  await userEvent.click(screen.getByRole("button", { name: "취소" }));
  expect(router.push).toHaveBeenCalledWith("/accounts/1");
  expect(router.replace).not.toHaveBeenCalled();
});
