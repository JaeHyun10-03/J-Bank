"use client";

import { useRouter } from "next/navigation";
import { useInfiniteQuery } from "@tanstack/react-query";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, InfoRows, ScreenTitle, StateText } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { formatDateTime, formatWon } from "@/lib/format";
import { useProducts } from "@/lib/products";
import type { components } from "@/types/api";

type ApiResponseContracts =
  components["schemas"]["ApiResponsePageResponseContractSummaryResponse"];

const STATUS_LABEL: Record<string, string> = {
  ACTIVE: "가입 중",
  MATURED: "만기",
  TERMINATED: "해지",
};

export default function MyContractsPage() {
  const router = useRouter();
  const customerId = useAuthStore((state) => state.customerId);
  const productsQuery = useProducts();

  const contractsQuery = useInfiniteQuery({
    queryKey: ["contracts", customerId],
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      const response = await apiClient.get<ApiResponseContracts>(
        `/customers/${customerId}/contracts`,
        { params: { page: pageParam, size: 20 } },
      );
      return response.data.data;
    },
    getNextPageParam: (last) => {
      const next = (last?.page ?? 0) + 1;
      return next < (last?.totalPages ?? 0) ? next : undefined;
    },
    enabled: !!customerId,
  });
  const contracts = (contractsQuery.data?.pages ?? []).flatMap((page) => page?.content ?? []);

  // 판매가 끝난 상품은 목록에 없어 이름을 알 수 없다. 상품 코드는 고객에게 보일 값이 아니다.
  const nameOf = (productCode: string | undefined) =>
    productsQuery.data?.find((p) => p.productCode === productCode)?.productName ?? "예적금 상품";

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>내 가입상품</ScreenTitle>
      <div className="flex w-full flex-col gap-[28px] px-[24px] pb-[24px]">
        {contractsQuery.isPending || productsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : contractsQuery.isError && contracts.length === 0 ? (
          <ErrorText>가입상품을 불러오지 못했습니다.</ErrorText>
        ) : contracts.length === 0 ? (
          <StateText>가입한 상품이 없어요</StateText>
        ) : (
          contracts.map((contract) => (
            <section key={contract.contractNumber} className="flex w-full flex-col gap-[8px]">
              <div className="flex items-baseline justify-between gap-[12px]">
                <h2 className="text-lg font-bold text-ink">{nameOf(contract.productCode)}</h2>
                <p className="shrink-0 text-sm font-semibold text-sub">
                  {STATUS_LABEL[contract.status ?? ""] ?? contract.status}
                </p>
              </div>
              <InfoRows
                rows={[
                  { label: "가입금액", value: formatWon(contract.subscriptionAmount) },
                  { label: "계약번호", value: contract.contractNumber },
                  { label: "가입일", value: formatDateTime(contract.subscribedAt) },
                  { label: "만기일", value: formatDateTime(contract.maturityAt) },
                ]}
              />
            </section>
          ))
        )}
        {contractsQuery.hasNextPage ? (
          <AppButton
            variant="secondary"
            disabled={contractsQuery.isFetchingNextPage}
            onClick={() => contractsQuery.fetchNextPage()}
          >
            더 보기
          </AppButton>
        ) : null}
      </div>
    </MobileScreen>
  );
}
