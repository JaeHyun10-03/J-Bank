"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { TextField } from "@/components/text-field";
import { getApiError } from "@/lib/api-error";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatPhoneNumber } from "@/lib/format";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import { requestPhoneCode } from "../request-phone-code";
import { useSignupGuard } from "../use-signup-guard";

export default function SignupPhonePage() {
  const router = useRouter();
  const wizard = useSignupWizardStore((s) => s);
  const [phone, setPhone] = useState(wizard.phone);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const valid = /^01\d{8,9}$/.test(phone);
  const samePhone = !!wizard.verificationId && phone === wizard.phone;
  const alreadyVerified = samePhone && wizard.verified;

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!valid || submitting) return;
    if (alreadyVerified) {
      router.push("/signup/pin");
      return;
    }
    // 뒤로 왔다가 같은 번호로 다시 누르면 아직 유효한 인증번호를 그대로 쓴다. 다시 요청하면 30초 제한에 걸린다.
    if (samePhone && wizard.otpExpiresAt > Date.now()) {
      router.push("/signup/otp");
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      await requestPhoneCode(phone);
      router.push("/signup/otp");
    } catch (err) {
      setError(resolveDomainError(getApiError(err)).message);
      setSubmitting(false);
    }
  }

  if (!useSignupGuard(!!wizard.name && !!wizard.ssnFront && !!wizard.ssnBack)) return null;

  return (
    <MobileScreen>
      <StepProgress step={3} total={SIGNUP_STEPS} />
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>휴대폰번호를 입력해주세요</ScreenTitle>
      <form onSubmit={handleSubmit} noValidate className="flex w-full flex-1 flex-col">
        <div className="w-full px-[24px] pb-[24px]">
          <TextField
            label="휴대폰번호"
            autoFocus
            inputMode="numeric"
            autoComplete="tel-national"
            placeholder="010-1234-5678"
            value={formatPhoneNumber(phone)}
            error={error}
            hint={
              alreadyVerified
                ? "인증을 마친 번호예요. 번호를 바꾸면 다시 인증해야 해요."
                : "이 번호가 로그인ID가 돼요."
            }
            onChange={(e) => {
              setPhone(e.target.value.replace(/\D/g, "").slice(0, 11));
              setError(null);
            }}
          />
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={!valid || submitting}>
            {alreadyVerified ? "다음" : "인증번호 받기"}
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
