import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { AxiosError, type AxiosResponse } from "axios";
import type { ReactElement } from "react";
import AccountClosePage from "@/app/accounts/[accountId]/close/page";
import TransactionsPage from "@/app/accounts/[accountId]/transactions/page";
import TransferConfirmPage from "@/app/accounts/[accountId]/transfer/confirm/page";
import TransferOtpPage from "@/app/accounts/[accountId]/transfer/otp/page";
import TransferInputPage from "@/app/accounts/[accountId]/transfer/page";
import SettingsPage from "@/app/menu/settings/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({
  useRouter: () => router,
  useParams: () => ({ accountId: "1" }),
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

/** 서버가 돌려준 오류. getApiError는 axios 오류의 response.data.error를 읽는다. */
function apiError(status: number, code: string) {
  return new AxiosError("실패", undefined, undefined, undefined, {
    status,
    data: { success: false, error: { code, message: "서버 문구" } },
  } as AxiosResponse);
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

beforeEach(() => {
  jest.resetAllMocks();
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

describe("고액 이체 인증번호", () => {
  async function sendPending(extra: object) {
    fillTransfer();
    post.mockResolvedValueOnce({
      data: { data: { status: "PENDING_OTP", transactionId: "21", ...extra } },
    });
    const confirm = show(<TransferConfirmPage />);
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

  it("로그아웃하면 이체 정보와 번호를 비운다", async () => {
    fillTransfer();
    useTransferWizardStore.getState().setPendingOtp({
      transactionId: "21",
      otpExpiresAt: new Date(Date.now() + 60_000).toISOString(),
      demoOtpCode: "482910",
    });
    show(<SettingsPage />);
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
        ],
        totalPages: 1,
        page: 0,
      },
    },
  });
  show(<TransactionsPage />);
  expect(await screen.findByText(/만기 원금/)).toBeTruthy();
  expect(screen.getByText(/^이자/)).toBeTruthy();
  expect(screen.queryByText(/MATURITY_PRINCIPAL/)).toBeNull();
});

it("가입 중인 상품이 있어 해지가 거절되면 이유를 알리고 완료로 보이지 않는다", async () => {
  remove.mockRejectedValueOnce(apiError(409, "ACC_013_ACTIVE_CONTRACT_EXISTS"));
  show(<AccountClosePage />);
  await userEvent.click(screen.getByRole("button", { name: "계좌해지" }));
  await userEvent.click(screen.getByRole("button", { name: "해지할게요" }));
  expect(await screen.findByText(/가입 중인 상품이 있어 해지할 수 없습니다/)).toBeTruthy();
  expect(screen.queryByText("계좌해지 완료")).toBeNull();
});
