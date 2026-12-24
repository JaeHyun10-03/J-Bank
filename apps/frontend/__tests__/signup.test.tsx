import { act, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import AccountOpenPage from "@/app/accounts/open/page";
import EddPage from "@/app/signup/edd/page";
import SignupOtpPage from "@/app/signup/otp/page";
import SignupPhonePage from "@/app/signup/phone/page";
import SignupPinPage from "@/app/signup/pin/page";
import SignupSsnPage from "@/app/signup/ssn/page";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { deriveBirthDate } from "@/lib/resident-reg-no";
import { useSignupWizardStore } from "@/lib/signup-wizard-store";
import { apiError, ok, renderWithClient } from "@/lib/test-support";

const router = { push: jest.fn(), replace: jest.fn(), back: jest.fn() };
jest.mock("next/navigation", () => ({ useRouter: () => router }));
jest.mock("../lib/api-client", () => ({
  apiClient: { get: jest.fn(), post: jest.fn(), delete: jest.fn() },
}));
const post = apiClient.post as jest.Mock;
const wizard = () => useSignupWizardStore.getState();

function fillUntilPhone() {
  wizard().setName("김테스트");
  wizard().setSsn("990101", "1234567");
}

function fillUntilOtp(changes: object = {}) {
  fillUntilPhone();
  wizard().setVerification({
    phone: "01012345678",
    verificationId: "v1",
    otpExpiresAt: Date.now() + 180_000,
    resendAt: Date.now() + 30_000,
    demoOtpCode: "482910",
    ...changes,
  });
}

function fillUntilPin() {
  fillUntilOtp();
  wizard().setVerified();
}

async function pressPin(pin: string) {
  for (const digit of pin) {
    await userEvent.click(screen.getByRole("button", { name: digit }));
  }
}

beforeEach(() => {
  jest.resetAllMocks();
  localStorage.clear();
  sessionStorage.clear();
  wizard().reset();
  useAuthStore.setState({ customerId: null, name: null });
});

describe("주민등록번호", () => {
  it.each([
    ["990101", "1234567", "1999-01-01"],
    ["000229", "3234567", "2000-02-29"],
    ["990229", "1234567", null],
    ["991301", "1234567", null],
    ["990101", "9234567", null],
  ])("%s-%s의 생년월일은 %s", (front, back, expected) => {
    expect(deriveBirthDate(front, back)).toBe(expected);
  });

  it("앞 단계를 건너뛰고 들어오면 처음 단계로 보낸다", () => {
    renderWithClient(<SignupSsnPage />);
    expect(router.replace).toHaveBeenCalledWith("/signup/name");
    expect(screen.queryByRole("textbox")).toBeNull();
  });
});

describe("휴대폰번호", () => {
  it("번호를 보내고 인증번호 화면으로 간다. 두 번 눌러도 한 번만 요청한다", async () => {
    fillUntilPhone();
    post.mockResolvedValue(ok({ verificationId: "v1", demoOtpCode: "482910" }));
    renderWithClient(<SignupPhonePage />);
    await userEvent.type(screen.getByLabelText("휴대폰번호"), "01012345678");
    await userEvent.dblClick(screen.getByRole("button", { name: "인증번호 받기" }));

    await waitFor(() => expect(router.push).toHaveBeenCalledWith("/signup/otp"));
    expect(post).toHaveBeenCalledTimes(1);
    expect(post).toHaveBeenCalledWith("/customers/phone-verifications", { phone: "01012345678" });
    expect(wizard()).toMatchObject({ verificationId: "v1", verified: false });
  });

  it("횟수 제한에 걸리면 이유를 보이고 넘어가지 않는다", async () => {
    fillUntilPhone();
    post.mockRejectedValue(apiError(429, "COMMON_008_TOO_MANY_REQUESTS"));
    renderWithClient(<SignupPhonePage />);
    await userEvent.type(screen.getByLabelText("휴대폰번호"), "01012345678");
    await userEvent.click(screen.getByRole("button", { name: "인증번호 받기" }));

    expect(await screen.findByText(/요청이 많습니다/)).toBeTruthy();
    expect(router.push).not.toHaveBeenCalled();
    expect(screen.getByRole("button", { name: "인증번호 받기" })).toHaveProperty("disabled", false);
  });

  it("인증을 마친 번호는 유지되고, 번호를 바꾸면 인증을 다시 받는다", async () => {
    fillUntilPin();
    post.mockResolvedValue(ok({ verificationId: "v2" }));
    renderWithClient(<SignupPhonePage />);
    const input = screen.getByLabelText("휴대폰번호") as HTMLInputElement;
    expect(input.value).toBe("010-1234-5678");
    expect(screen.getByRole("button", { name: "다음" })).toBeTruthy();

    await userEvent.clear(input);
    await userEvent.type(input, "01099998888");
    await userEvent.click(screen.getByRole("button", { name: "인증번호 받기" }));
    await waitFor(() => expect(wizard()).toMatchObject({ verificationId: "v2", verified: false }));
  });
});

describe("인증번호", () => {
  it("맞으면 인증을 마치고 비밀번호 단계로 간다", async () => {
    fillUntilOtp();
    post.mockResolvedValue(ok(null));
    renderWithClient(<SignupOtpPage />);
    expect(screen.getByText("데모용 인증번호 482910")).toBeTruthy();
    await userEvent.type(screen.getByLabelText("인증번호"), "482910");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));

    expect(post).toHaveBeenCalledWith("/customers/phone-verifications/v1/confirm", {
      otpCode: "482910",
    });
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/signup/pin"));
    expect(wizard().verified).toBe(true);
  });

  it("틀리면 넘어가지 않고 다시 입력할 수 있다", async () => {
    fillUntilOtp({ demoOtpCode: "" });
    post.mockRejectedValue(apiError(400, "AUTH_004_OTP_MISMATCH"));
    renderWithClient(<SignupOtpPage />);
    expect(screen.queryByText(/데모용/)).toBeNull();
    await userEvent.type(screen.getByLabelText("인증번호"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));

    expect(await screen.findByText("인증번호가 일치하지 않습니다.")).toBeTruthy();
    expect(wizard().verified).toBe(false);
    expect(router.replace).not.toHaveBeenCalled();
    expect(screen.getByLabelText("인증번호")).toHaveProperty("disabled", false);
  });

  it("서버가 인증을 버리면 다시 받아야 한다", async () => {
    fillUntilOtp({ resendAt: 0 });
    post.mockRejectedValueOnce(apiError(400, "AUTH_006_PHONE_VERIFICATION_REQUIRED"));
    renderWithClient(<SignupOtpPage />);
    await userEvent.type(screen.getByLabelText("인증번호"), "000000");
    await userEvent.click(screen.getByRole("button", { name: "확인" }));
    expect(await screen.findByText(/인증번호를 다시 받아주세요/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "확인" })).toBeNull();

    post.mockResolvedValueOnce(ok({ verificationId: "v2", demoOtpCode: "111111" }));
    await userEvent.click(screen.getByRole("button", { name: "인증번호 다시 받기" }));
    expect(await screen.findByText("데모용 인증번호 111111")).toBeTruthy();
    expect(screen.getByRole("button", { name: "확인" })).toBeTruthy();
  });

  it("3분이 지나면 확인 대신 다시 받기를 보인다", () => {
    fillUntilOtp({ otpExpiresAt: Date.now() - 1, resendAt: 0 });
    renderWithClient(<SignupOtpPage />);
    expect(screen.getByText(/인증 시간이 지났어요/)).toBeTruthy();
    expect(screen.queryByRole("button", { name: "확인" })).toBeNull();
    expect(screen.getByRole("button", { name: "인증번호 다시 받기" })).toBeTruthy();
  });
});

describe("간편비밀번호와 가입", () => {
  it("인증을 마치지 않으면 처음 단계로 보낸다", () => {
    fillUntilOtp();
    renderWithClient(<SignupPinPage />);
    expect(router.replace).toHaveBeenCalledWith("/signup/name");
  });

  it("가입하고 로그인한 뒤 계좌개설로 간다. 개인정보는 비운다", async () => {
    fillUntilPin();
    post
      .mockResolvedValueOnce(ok({ customerId: "7", eddRequired: false }))
      .mockResolvedValueOnce(ok({ customerId: "7", name: "김테스트" }));
    renderWithClient(<SignupPinPage />);
    await pressPin("135790");
    expect(screen.getByText("다시 한 번 입력해주세요")).toBeTruthy();
    await pressPin("135790");

    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/accounts/open"));
    expect(post.mock.calls[0]).toEqual([
      "/customers",
      expect.objectContaining({
        loginId: "01012345678",
        phoneVerificationId: "v1",
        birthDate: "1999-01-01",
      }),
    ]);
    // 가입 값을 지울 때 첫 단계로 되돌려 보내지 않는다.
    expect(router.replace).toHaveBeenCalledTimes(1);
    expect(wizard()).toMatchObject({ name: "", ssnBack: "", phone: "", completed: true });
    expect(useAuthStore.getState().customerId).toBe("7");
  });

  it("추가 확인 대상이면 EDD로 간다", async () => {
    fillUntilPin();
    post
      .mockResolvedValueOnce(ok({ customerId: "7", eddRequired: true }))
      .mockResolvedValueOnce(ok({ customerId: "7", name: "김테스트" }));
    renderWithClient(<SignupPinPage />);
    await pressPin("135790135790");
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/signup/edd"));
  });

  it("두 번 넣은 번호가 다르면 가입하지 않고 처음부터 다시 받는다", async () => {
    fillUntilPin();
    renderWithClient(<SignupPinPage />);
    await pressPin("135790135791");
    expect(await screen.findByText(/비밀번호가 서로 달라요/)).toBeTruthy();
    expect(post).not.toHaveBeenCalled();
  });

  it("가입은 됐는데 로그인만 실패하면 로그인 화면으로 보낸다", async () => {
    fillUntilPin();
    post
      .mockResolvedValueOnce(ok({ customerId: "7", eddRequired: false }))
      .mockRejectedValueOnce(apiError(500, "COMMON_006_INTERNAL_ERROR"));
    renderWithClient(<SignupPinPage />);
    await pressPin("135790135790");
    await waitFor(() => expect(router.replace).toHaveBeenCalledWith("/login"));
    expect(localStorage.getItem("jbank_last_login_id")).toBe("01012345678");
  });

  it.each([
    ["ACC_001_DUPLICATE_RESIDENT_REG_NO", "로그인하러 가기", "link"],
    ["ACC_011_DUPLICATE_LOGIN_ID", "로그인하러 가기", "link"],
    ["AUTH_006_PHONE_VERIFICATION_REQUIRED", "휴대폰 인증 다시 받기", "button"],
    ["COMMON_009_SERVICE_UNAVAILABLE", "다시 시도하기", "button"],
  ])("%s로 거절되면 '%s'를 보인다", async (code, label, role) => {
    fillUntilPin();
    post.mockRejectedValueOnce(apiError(409, code));
    renderWithClient(<SignupPinPage />);
    await pressPin("135790135790");
    expect(await screen.findByRole(role, { name: label })).toBeTruthy();
    expect(router.replace).not.toHaveBeenCalled();
  });

  it("인증번호·주민등록번호·비밀번호를 브라우저 저장소에 남기지 않는다", async () => {
    fillUntilPin();
    post
      .mockResolvedValueOnce(ok({ customerId: "7" }))
      .mockResolvedValueOnce(ok({ customerId: "7", name: "김테스트" }));
    renderWithClient(<SignupPinPage />);
    await pressPin("135790135790");
    await waitFor(() => expect(router.replace).toHaveBeenCalled());
    const stored = JSON.stringify([{ ...localStorage }, { ...sessionStorage }]);
    expect(stored).toContain("jbank");
    for (const secret of ["1234567", "990101", "135790", "482910"]) {
      // 로그인ID로 저장한 휴대폰번호에 우연히 들어 있는 숫자는 뺀다.
      expect(stored.replaceAll("01012345678", "")).not.toContain(secret);
    }
  });
});

describe("가입이 끝난 뒤", () => {
  it("뒤로 가서 가입 화면을 열어도 홈으로 보내고 가입 요청을 보내지 않는다", () => {
    wizard().complete();
    renderWithClient(<SignupPinPage />);
    expect(router.replace).toHaveBeenCalledWith("/");
    expect(screen.queryByText("간편비밀번호")).toBeNull();
    expect(post).not.toHaveBeenCalled();
  });

  it("계좌개설은 마지막 단계로 보이고 뒤로 가면 홈이다", async () => {
    wizard().complete();
    renderWithClient(<AccountOpenPage />);
    const progress = screen.getByRole("progressbar");
    expect(progress.getAttribute("aria-valuenow")).toBe("6");
    expect(progress.getAttribute("aria-valuemax")).toBe("6");
    await userEvent.click(screen.getByRole("button", { name: "뒤로가기" }));
    expect(router.replace).toHaveBeenCalledWith("/");
  });

  it("나중에 여는 추가 계좌에는 가입 진행 표시가 없다", () => {
    renderWithClient(<AccountOpenPage />);
    expect(screen.queryByRole("progressbar")).toBeNull();
  });

  it("추가 확인을 하지 않은 고객에게 EDD로 가는 길을 보인다", async () => {
    post.mockRejectedValueOnce(apiError(403, "ACC_005_CDD_NOT_COMPLETED"));
    renderWithClient(<AccountOpenPage />);
    await userEvent.click(screen.getByRole("button", { name: "계좌 개설하기" }));
    const link = await screen.findByRole("link", { name: "추가 확인하러 가기" });
    expect(link.getAttribute("href")).toBe("/signup/edd");
  });

  it("EDD에서 뒤로 가면 홈이고, 제출하면 계좌개설로 간다", async () => {
    act(() => useAuthStore.setState({ customerId: "7", name: "김테스트" }));
    post.mockResolvedValue(ok({}));
    renderWithClient(<EddPage />);
    await userEvent.click(screen.getByRole("button", { name: "뒤로가기" }));
    expect(router.replace).toHaveBeenLastCalledWith("/");

    await userEvent.type(screen.getByLabelText("거래목적"), "급여");
    await userEvent.type(screen.getByLabelText("자금원천"), "근로소득");
    await userEvent.type(screen.getByLabelText("증빙자료 참조번호"), "DOC-1");
    await userEvent.click(screen.getByRole("button", { name: "제출" }));
    await waitFor(() => expect(router.replace).toHaveBeenLastCalledWith("/accounts/open"));
  });
});
