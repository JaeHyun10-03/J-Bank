"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { useSignupWizardStore } from "@/lib/signup-wizard-store";
import type { components } from "@/types/api";

const eddSchema = z.object({
  transactionPurpose: z.string().trim().min(1, "거래목적을 입력하세요"),
  fundSource: z.string().trim().min(1, "자금원천을 입력하세요"),
  supportingDocumentRef: z.string().trim().min(1, "증빙자료 참조번호를 입력하세요"),
});

type EddForm = z.infer<typeof eddSchema>;
type ApiResponseEddRegisterResponse = components["schemas"]["ApiResponseEddRegisterResponse"];

/** 강화된 고객확인(EDD). 가입할 때 대상으로 판정된 고객만 거친다. */
export default function EddPage() {
  const router = useRouter();
  const customerId = useAuthStore((state) => state.customerId);
  const leaveLastStep = useSignupWizardStore((state) => state.leaveLastStep);
  const [formError, setFormError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<EddForm>({ resolver: zodResolver(eddSchema) });

  async function onSubmit(values: EddForm) {
    setFormError(null);
    if (!customerId) {
      setFormError("로그인 정보가 없습니다. 다시 로그인해주세요.");
      return;
    }
    try {
      await apiClient.post<ApiResponseEddRegisterResponse>(`/customers/${customerId}/edd`, values);
      router.replace("/accounts/open");
    } catch (error) {
      const apiError = getApiError(error);
      setFormError(
        apiError?.code === "ACC_003_EDD_EVIDENCE_INSUFFICIENT"
          ? "소명자료가 부족합니다. 자금원천과 증빙자료를 보완해주세요."
          : resolveDomainError(apiError).message,
      );
    }
  }

  return (
    <MobileScreen>
      {/* 가입은 이미 끝났다. 가입 단계로 돌아가지 않고 홈으로 간다. */}
      <MobileNavBar
        onBack={() => {
          leaveLastStep();
          router.replace("/");
        }}
      />
      <ScreenTitle description="안전한 거래를 위해 거래목적과 자금원천을 알려주세요. 확인이 끝나야 계좌를 만들 수 있어요.">
        추가 확인이 필요해요
      </ScreenTitle>
      <form onSubmit={handleSubmit(onSubmit)} noValidate className="flex w-full flex-1 flex-col">
        <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
          <TextField
            label="거래목적"
            placeholder="예: 급여 수령"
            error={errors.transactionPurpose?.message}
            {...register("transactionPurpose")}
          />
          <TextField
            label="자금원천"
            placeholder="예: 근로소득"
            error={errors.fundSource?.message}
            {...register("fundSource")}
          />
          <TextField
            label="증빙자료 참조번호"
            placeholder="예: DOC-2026-001"
            error={errors.supportingDocumentRef?.message}
            {...register("supportingDocumentRef")}
          />
          <ErrorText>{formError}</ErrorText>
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={isSubmitting}>
            제출
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
