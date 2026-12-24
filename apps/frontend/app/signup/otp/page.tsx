"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { OtpForm } from "@/components/otp-form";
import { ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatPhoneNumber } from "@/lib/format";
import { useSecondsLeft } from "@/lib/otp";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import { requestPhoneCode } from "../request-phone-code";
import { useSignupGuard } from "../use-signup-guard";

export default function SignupOtpPage() {
  const router = useRouter();
  const wizard = useSignupWizardStore((s) => s);
  const [error, setError] = useState<string | null>(null);
  // 서버가 버린 인증 ID. 새로 받으면 ID가 달라져 저절로 풀린다.
  const [discardedId, setDiscardedId] = useState<string | null>(null);
  const [resending, setResending] = useState(false);
  const resendIn = useSecondsLeft(wizard.resendAt);

  async function handleResend() {
    if (resending || resendIn > 0) return;
    setResending(true);
    setError(null);
    try {
      await requestPhoneCode(wizard.phone);
    } catch (err) {
      setError(resolveDomainError(getApiError(err)).message);
    } finally {
      setResending(false);
    }
  }

  async function handleConfirm(otpCode: string) {
    setError(null);
    try {
      await apiClient.post(`/customers/phone-verifications/${wizard.verificationId}/confirm`, {
        otpCode,
      });
      wizard.setVerified();
      // 뒤로 가면 이미 쓴 인증번호 화면이 아니라 휴대폰번호로 돌아가게 이 화면을 기록에서 뺀다.
      router.replace("/signup/pin");
    } catch (err) {
      const apiError = getApiError(err);
      if (apiError?.code === "AUTH_006_PHONE_VERIFICATION_REQUIRED") {
        setDiscardedId(wizard.verificationId);
      } else {
        setError(resolveDomainError(apiError).message);
      }
    }
  }

  if (!useSignupGuard(!!wizard.verificationId)) return null;

  const discarded = discardedId === wizard.verificationId;
  const resendLabel =
    resendIn > 0 ? `인증번호 다시 받기 (${resendIn}초 뒤)` : "인증번호 다시 받기";

  return (
    <MobileScreen>
      <StepProgress step={4} total={SIGNUP_STEPS} />
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle description={`${formatPhoneNumber(wizard.phone)} 번호를 확인할게요.`}>
        인증번호를 입력해주세요
      </ScreenTitle>
      <OtpForm
        key={wizard.verificationId}
        expiresAt={wizard.otpExpiresAt}
        demoOtpCode={wizard.demoOtpCode}
        expired={discarded}
        error={error}
        expiredMessage={
          // 만료 뒤 다시 받기까지 실패하면 그 이유를 보인다.
          error ??
          (discarded
            ? "인증번호를 다시 받아주세요. 여러 번 틀리면 새 번호가 필요해요."
            : "인증 시간이 지났어요. 인증번호를 다시 받아주세요.")
        }
        restartLabel={resendLabel}
        restartDisabled={resendIn > 0 || resending}
        onRestart={handleResend}
        onSubmit={handleConfirm}
        extra={
          <button
            type="button"
            disabled={resendIn > 0 || resending}
            onClick={handleResend}
            className="min-h-[44px] self-start rounded-control text-base font-semibold text-point disabled:text-sub"
          >
            {resendLabel}
          </button>
        }
      />
    </MobileScreen>
  );
}
