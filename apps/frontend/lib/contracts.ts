import { useQuery } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import type { components } from "@/types/api";

export type Contract = components["schemas"]["ContractSummaryResponse"];
export type Payout = components["schemas"]["ContractPayoutResponse"];
export type ApiResponsePayout = components["schemas"]["ApiResponseContractPayoutResponse"];
type ApiResponseUnpaid = components["schemas"]["ApiResponseListContractSummaryResponse"];

/** 고객의 계약 캐시 전체를 가리키는 키 앞부분. 가입하거나 돈을 받은 뒤 한꺼번에 갱신한다. */
export function contractsKey(customerId: string | null) {
  return ["contracts", customerId] as const;
}

/** 받지 못한 돈이 있는 계약 모두. 목록은 나눠 받으므로 뒤쪽에 있는 계약을 놓치지 않게 따로 받는다. */
export function useUnpaidContracts() {
  const customerId = useAuthStore((state) => state.customerId);
  return useQuery({
    queryKey: [...contractsKey(customerId), "unpaid"],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseUnpaid>(
        `/customers/${customerId}/contracts/unpaid`,
      );
      return response.data.data ?? [];
    },
    enabled: !!customerId,
  });
}

/** 세금 두 가지의 합. 금액은 문자열로 오므로 그대로 더하면 이어 붙는다. */
export function totalTax(tax: { incomeTax?: number | null; localIncomeTax?: number | null }) {
  return Number(tax.incomeTax ?? 0) + Number(tax.localIncomeTax ?? 0);
}
