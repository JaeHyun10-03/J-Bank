import { useQuery } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import type { components } from "@/types/api";

export type Product = components["schemas"]["ProductSummaryResponse"];
type ApiResponseProducts = components["schemas"]["ApiResponsePageResponseProductSummaryResponse"];

/** 서버가 지금 파는 상품. 화면은 이 목록에 있는 상품만 보인다. */
export function useProducts() {
  return useQuery({
    queryKey: ["products"],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseProducts>("/products", {
        params: { page: 0, size: 100 },
      });
      return response.data.data?.content ?? [];
    },
  });
}

/** 0.0350 -> "연 3.50%". 중도해지 금리는 자릿수가 더 길 수 있어 네 자리까지 보인다. */
export function formatRate(rate: number | string | null | undefined): string {
  const percent = (Number(rate ?? 0) * 100).toLocaleString("ko-KR", {
    minimumFractionDigits: 2,
    maximumFractionDigits: 4,
  });
  return `연 ${percent}%`;
}

/** 만기 전에 해지할 때의 금리표를 화면의 줄로 바꾼다. 값과 구간은 모두 서버가 준 것이다. */
export function earlyTerminationRows(rates: Product["earlyTerminationRates"]) {
  const tiers = rates?.tiers ?? [];
  return [
    { label: "1개월 미만", value: formatRate(rates?.firstMonthRate) },
    ...tiers.map((tier, i) => {
      const from = tier.fromPercent ? `가입 기간의 ${tier.fromPercent}% 이상` : "1개월 이상";
      const until = tiers[i + 1] ? `, ${tiers[i + 1].fromPercent}% 미만` : "";
      return { label: from + until, value: formatRate(tier.rate) };
    }),
  ];
}
