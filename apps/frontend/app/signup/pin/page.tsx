"use client";

import { useEffect, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { PinDots, PinKeypad } from "@/components/pin-keypad";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { saveLastLoginId } from "@/lib/last-login-id";
import { deriveBirthDate } from "@/lib/resident-reg-no";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import type { components } from "@/types/api";
import { useSignupGuard } from "../use-signup-guard";

type ApiResponseCustomerRegisterResponse =
  components["schemas"]["ApiResponseCustomerRegisterResponse"];
type ApiResponseLoginResponse = components["schemas"]["ApiResponseLoginResponse"];

/** 이미 가입한 사람이라 다시 시도해도 소용없는 거절. */
const ALREADY_JOINED: Record<string, string> = {
  ACC_001_DUPLICATE_RESIDENT_REG_NO: "같은 주민등록번호로 가입한 계정이 있어요. 로그인해주세요.",
  ACC_011_DUPLICATE_LOGIN_ID: "같은 휴대폰번호로 가입한 계정이 있어요. 로그인해주세요.",
};

type Failure = { kind: "joined" | "verification" | "retry"; message: string };

export default function SignupPinPage() {
  const router = useRouter();
  const wizard = useSignupWizardStore((s) => s);
  const login = useAuthStore((s) => s.login);
  const [firstPin, setFirstPin] = useState<string | null>(null);
  const [pin, setPin] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [error, setError] = useState<string | null>(null);
  const [failure, setFailure] = useState<Failure | null>(null);

  function resetPin() {
    setFirstPin(null);
    setPin("");
  }

  useEffect(() => {
    if (pin.length !== 6) return;
    if (firstPin === null) {
      setFirstPin(pin);
      setPin("");
      setError(null);
    } else if (pin !== firstPin) {
      setError("비밀번호가 서로 달라요. 처음부터 다시 입력해주세요.");
      resetPin();
    } else {
      submit(pin);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pin]);

  async function submit(password: string) {
    // 상태 값은 다음 렌더에야 바뀐다. 빠르게 두 번 눌러도 가입 요청이 한 번만 나가게 ref로 막는다.
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setFailure(null);
    try {
      await register(password);
    } catch (err) {
      setFailure(toFailure(getApiError(err)));
      // 성공하면 다음 화면으로 넘어갈 때까지 잠가 둔다.
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  async function register(password: string) {
    const { name, ssnFront, ssnBack, phone, verificationId } = wizard;
    const registered = (
      await apiClient.post<ApiResponseCustomerRegisterResponse>("/customers", {
        name,
        loginId: phone,
        password,
        residentRegNo: `${ssnFront}-${ssnBack}`,
        birthDate: deriveBirthDate(ssnFront, ssnBack),
        phone,
        identityVerificationMethod: "NON_FACE_TO_FACE",
        phoneVerificationId: verificationId,
      })
    ).data.data;
    saveLastLoginId(phone);

    let next = registered?.eddRequired ? "/signup/edd" : "/accounts/open";
    try {
      const loggedIn = (
        await apiClient.post<ApiResponseLoginResponse>("/auth/login", { loginId: phone, password })
      ).data.data;
      login(loggedIn?.customerId ?? registered?.customerId ?? "", loggedIn?.name ?? name);
    } catch {
      // 가입은 이미 끝났다. 실패로 보이면 다시 가입하려다 중복으로 거절되므로 로그인 화면으로 보낸다.
      next = "/login";
    }
    // 가입 값(주민등록번호 등)을 지우고, 뒤로 가도 가입 단계가 다시 열리지 않게 한다.
    wizard.complete();
    router.replace(next);
  }

  function restartVerification() {
    wizard.clearVerification();
    router.replace("/signup/phone");
  }

  const ready = !!wizard.name && !!wizard.ssnFront && wizard.verified;
  if (!useSignupGuard(ready)) return null;

  if (failure) {
    return (
      <MobileScreen>
        <StepProgress step={5} total={SIGNUP_STEPS} />
        <ScreenTitle className="pt-[56px]" description={<span role="alert">{failure.message}</span>}>
          {failure.kind === "joined" ? "이미 가입한 계정이 있어요" : "가입하지 못했어요"}
        </ScreenTitle>
        <BottomActions>
          {failure.kind === "joined" ? (
            <AppLinkButton href="/login">로그인하러 가기</AppLinkButton>
          ) : failure.kind === "verification" ? (
            <AppButton onClick={restartVerification}>휴대폰 인증 다시 받기</AppButton>
          ) : (
            <>
              <AppButton
                variant="secondary"
                disabled={submitting}
                onClick={() => {
                  resetPin();
                  setFailure(null);
                }}
              >
                비밀번호 다시 설정하기
              </AppButton>
              <AppButton disabled={submitting} onClick={() => submit(pin)}>
                다시 시도하기
              </AppButton>
            </>
          )}
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <StepProgress step={5} total={SIGNUP_STEPS} />
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle
        className="text-center"
        description={
          submitting
            ? "가입하고 있어요..."
            : firstPin === null
              ? "로그인할 때 쓸 숫자 6자리를 입력해주세요"
              : "다시 한 번 입력해주세요"
        }
      >
        간편비밀번호
      </ScreenTitle>
      <PinDots value={pin} />
      <ErrorText className="px-[24px] pt-[24px] text-center">{error}</ErrorText>
      <div className="sticky bottom-0 mt-auto w-full bg-white pt-[24px]">
        {firstPin !== null && !submitting ? (
          <div className="flex w-full justify-center pb-[12px]">
            <button
              type="button"
              onClick={() => {
                resetPin();
                setError(null);
              }}
              className="min-h-[44px] rounded-control px-[12px] text-base font-medium text-sub"
            >
              비밀번호 다시 설정하기
            </button>
          </div>
        ) : null}
        <PinKeypad
          onDigit={(d) => !submitting && setPin((cur) => (cur.length < 6 ? cur + d : cur))}
          onBackspace={() => !submitting && setPin((cur) => cur.slice(0, -1))}
        />
      </div>
    </MobileScreen>
  );
}

function toFailure(apiError: components["schemas"]["ErrorDetail"] | undefined): Failure {
  const code = apiError?.code ?? "";
  if (code in ALREADY_JOINED) return { kind: "joined", message: ALREADY_JOINED[code] };
  if (code === "AUTH_006_PHONE_VERIFICATION_REQUIRED") {
    return {
      kind: "verification",
      message: "휴대폰 인증을 마친 지 10분이 지났거나 이미 쓴 인증이에요. 다시 인증해주세요.",
    };
  }
  return { kind: "retry", message: resolveDomainError(apiError).message };
}
