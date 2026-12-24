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

/** 0.0350 -> "연 3.50%" */
export function formatRate(rate: number | string | null | undefined): string {
  return `연 ${(Number(rate ?? 0) * 100).toFixed(2)}%`;
}
