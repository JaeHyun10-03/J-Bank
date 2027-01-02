"use client";

import Link from "next/link";
import { useParams, useRouter } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { formatDateTime, formatWon, isPositiveAmount } from "@/lib/format";
import type { components } from "@/types/api";

type ApiResponseAccountDetailResponse = components["schemas"]["ApiResponseAccountDetailResponse"];
type ApiResponseBalanceResponse = components["schemas"]["ApiResponseBalanceResponse"];

const STATUS_LABEL: Record<string, string> = {
  ACTIVE: "정상",
  SUSPENDED: "정지",
  DORMANT: "휴면",
  CLOSED: "해지",
};

export default function AccountDetailPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();

  const detailQuery = useQuery({
    queryKey: ["account", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseAccountDetailResponse>(
        `/accounts/${accountId}`,
      );
      return response.data.data;
    },
  });
  const balanceQuery = useQuery({
    queryKey: ["account-balance", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseBalanceResponse>(
        `/accounts/${accountId}/balance`,
      );
      return response.data.data;
    },
  });

  const forbidden =
    getApiError(detailQuery.error)?.code === "COMMON_003_FORBIDDEN" ||
    getApiError(balanceQuery.error)?.code === "COMMON_003_FORBIDDEN";
  const status = detailQuery.data?.status;
  const balance = balanceQuery.data;

  return (
    <MobileScreen className="bg-page">
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>계좌상세</ScreenTitle>
      <div className="w-full px-[16px] pb-[24px]">
        {forbidden ? (
          <ErrorText>본인 소유의 계좌만 조회할 수 있습니다.</ErrorText>
        ) : detailQuery.isLoading || balanceQuery.isLoading ? (
          <StateText>불러오는 중...</StateText>
        ) : detailQuery.isError || balanceQuery.isError ? (
          <ErrorText>계좌 정보를 불러오지 못했습니다.</ErrorText>
        ) : (
          <div className="flex w-full flex-col gap-[16px] rounded-card bg-white p-[20px]">
            <div className="flex items-center justify-between gap-[8px]">
              <p className="text-base font-medium text-sub">{detailQuery.data?.accountNumber}</p>
              <span className="shrink-0 rounded-full bg-page px-[10px] py-[4px] text-sm font-medium text-sub">
                {STATUS_LABEL[status ?? ""] ?? status}
              </span>
            </div>
            <p className="text-3xl font-bold text-ink [overflow-wrap:anywhere]">
              {formatWon(balance?.balance)}
            </p>
            <div className="flex flex-col gap-[4px] text-sm text-sub">
              {isPositiveAmount(balance?.holdAmount) ? (
                <p>
                  출금 가능 {formatWon(balance?.availableBalance)} (지급정지{" "}
                  {formatWon(balance?.holdAmount)})
                </p>
              ) : null}
              <p>개설일 {formatDateTime(detailQuery.data?.openedAt)}</p>
            </div>
            <AppLinkButton variant="secondary" href={`/accounts/${accountId}/transactions`}>
              거래내역
            </AppLinkButton>
            {status === "ACTIVE" ? (
              <div className="grid w-full grid-cols-[repeat(auto-fit,minmax(5rem,1fr))] gap-[8px]">
                <AppLinkButton variant="secondary" href={`/accounts/${accountId}/deposit`}>
                  입금
                </AppLinkButton>
                <AppLinkButton variant="secondary" href={`/accounts/${accountId}/withdraw`}>
                  출금
                </AppLinkButton>
                <AppLinkButton href={`/accounts/${accountId}/transfer`}>이체</AppLinkButton>
              </div>
            ) : (
              <p className="text-base text-sub">정상 계좌가 아니라 입금·출금·이체를 할 수 없어요.</p>
            )}
            {status === "CLOSED" ? null : (
              <Link
                href={`/accounts/${accountId}/close`}
                className="flex min-h-[44px] w-full items-center justify-center rounded-control text-sm text-sub"
              >
                계좌해지
              </Link>
            )}
          </div>
        )}
      </div>
    </MobileScreen>
  );
}
