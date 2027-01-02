"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { BottomSheet } from "@/components/bottom-sheet";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { myAccountsKey } from "@/lib/my-accounts";

export default function AccountClosePage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const [asking, setAsking] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<{ code?: string; message: string } | null>(null);
  const [closed, setClosed] = useState(false);

  async function submit() {
    setAsking(false);
    setSubmitting(true);
    setError(null);
    try {
      await apiClient.delete(`/accounts/${accountId}`);
      // 갱신 예약(invalidate)만 하면 새 응답이 올 때까지 홈이 옛 목록으로 해지 계좌를 그린다. 아예 버린다.
      queryClient.removeQueries({ queryKey: myAccountsKey(customerId) });
      setClosed(true);
    } catch (err) {
      const apiError = getApiError(err);
      setError({ code: apiError?.code, message: resolveDomainError(apiError).message });
    } finally {
      setSubmitting(false);
    }
  }

  if (closed) {
    return (
      <MobileScreen>
        <ScreenTitle className="pt-[56px]" description="계좌가 해지됐습니다.">
          계좌해지 완료
        </ScreenTitle>
        <BottomActions>
          <AppButton onClick={() => router.replace("/")}>홈으로</AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle description="잔액과 지급정지 금액이 모두 0원이고, 가입 중인 상품과 진행 중인 예약·자동이체가 없어야 해지할 수 있어요.">
        계좌해지
      </ScreenTitle>
      <ErrorText className="px-[24px]">{error?.message}</ErrorText>
      <BottomActions>
        {error?.code === "ACC_014_SCHEDULED_TRANSFER_EXISTS" ? (
          <AppLinkButton variant="secondary" href="/scheduled-transfers">
            예약·자동이체 보기
          </AppLinkButton>
        ) : null}
        {error?.code === "ACC_013_ACTIVE_CONTRACT_EXISTS" ? (
          <AppLinkButton variant="secondary" href="/contracts">
            내 가입상품 보기
          </AppLinkButton>
        ) : null}
        <AppButton variant="danger" disabled={submitting} onClick={() => setAsking(true)}>
          계좌해지
        </AppButton>
      </BottomActions>
      {asking ? (
        <BottomSheet title="정말 해지하시겠어요?" onClose={() => setAsking(false)}>
          <p className="pb-[24px] text-base text-sub">이 작업은 되돌릴 수 없어요.</p>
          <AppButton variant="danger" onClick={submit}>
            해지할게요
          </AppButton>
        </BottomSheet>
      ) : null}
    </MobileScreen>
  );
}
