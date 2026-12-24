import { useQuery } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import type { components } from "@/types/api";

type ApiResponsePage =
  components["schemas"]["ApiResponsePageResponseCustomerAccountSummaryResponse"];
export type MyAccount = components["schemas"]["CustomerAccountSummaryResponse"];

/** 입금·출금·이체·가입은 정상 계좌만 받는다. 정지·휴면·해지 계좌는 서버가 거절한다. */
export const TRADABLE_STATUSES = "ACTIVE";

/** 홈에서 보일 계좌. 정지·휴면은 잔액이 남아 있을 수 있어 해지만 뺀다. */
export const VISIBLE_STATUSES = "ACTIVE,SUSPENDED,DORMANT";

/** 고객의 계좌 목록 캐시 전체를 가리키는 키 앞부분. 개설·이체·해지 후 한꺼번에 비우거나 갱신한다. */
export function myAccountsKey(customerId: string | null) {
  return ["accounts", customerId] as const;
}

/**
 * 내 계좌 첫 페이지. 화면은 20건만 받으므로 받은 뒤에 거르면 해지 계좌가 쌓인 고객의 정상 계좌를
 * 놓친다. 그래서 서버에서 상태로 거른다. 여러 상태는 쉼표로 잇는다 — axios는 배열을 status[]=로
 * 보내 백엔드가 읽지 못한다.
 */
export function useMyAccounts(statuses: typeof TRADABLE_STATUSES | typeof VISIBLE_STATUSES) {
  const customerId = useAuthStore((state) => state.customerId);
  return useQuery({
    queryKey: [...myAccountsKey(customerId), statuses],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponsePage>(`/customers/${customerId}/accounts`, {
        params: { page: 0, size: 20, status: statuses },
      });
      return response.data.data?.content ?? [];
    },
    enabled: !!customerId,
  });
}
