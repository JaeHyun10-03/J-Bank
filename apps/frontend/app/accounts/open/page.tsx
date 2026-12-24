"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { myAccountsKey } from "@/lib/my-accounts";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import type { components } from "@/types/api";

type ApiResponseAccountOpenResponse = components["schemas"]["ApiResponseAccountOpenResponse"];

export default function AccountOpenPage() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const { atLastStep, leaveLastStep } = useSignupWizardStore((state) => state);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [needsEdd, setNeedsEdd] = useState(false);
  const [accountNumber, setAccountNumber] = useState<string | null>(null);

  async function submit() {
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const response = await apiClient.post<ApiResponseAccountOpenResponse>("/accounts", {
        productType: "CHECKING",
        initialDeposit: 0,
      });
      setAccountNumber(response.data.data?.accountNumber ?? null);
      queryClient.invalidateQueries({ queryKey: myAccountsKey(customerId) });
    } catch (error) {
      const apiError = getApiError(error);
      setNeedsEdd(apiError?.code === "ACC_005_CDD_NOT_COMPLETED");
      setErrorMessage(resolveDomainError(apiError).message);
    } finally {
      setSubmitting(false);
    }
  }

  function goHome() {
    leaveLastStep();
    router.replace("/");
  }

  const progress = atLastStep ? <StepProgress step={SIGNUP_STEPS} total={SIGNUP_STEPS} /> : null;

  if (accountNumber) {
    return (
      <MobileScreen>
        {progress}
        <ScreenTitle className="pt-[56px]" description={`${accountNumber} 계좌가 개설됐습니다.`}>
          계좌개설 완료
        </ScreenTitle>
        <BottomActions>
          <AppButton onClick={goHome}>홈으로</AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      {progress}
      {/* 가입 직후라면 바로 앞 기록이 가입 단계다. 어디서 왔든 홈으로 보낸다. */}
      <MobileNavBar onBack={goHome} />
      <ScreenTitle description="입출금이 자유로운 계좌를 만들어요. 만들고 나면 바로 입금하고 송금할 수 있어요.">
        계좌개설
      </ScreenTitle>
      <ErrorText className="px-[24px]">{errorMessage}</ErrorText>
      <BottomActions>
        {needsEdd ? (
          // 추가 확인을 미루고 홈으로 나갔던 고객이 다시 이어 갈 길이다.
          <AppLinkButton href="/signup/edd">추가 확인하러 가기</AppLinkButton>
        ) : (
          <AppButton disabled={submitting} onClick={submit}>
            계좌 개설하기
          </AppButton>
        )}
      </BottomActions>
    </MobileScreen>
  );
}
