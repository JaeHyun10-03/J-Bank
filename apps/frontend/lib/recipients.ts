import { useQuery } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import type { components } from "@/types/api";

export type Recipient = components["schemas"]["RecipientResponse"];
type ApiResponseRecipient = components["schemas"]["ApiResponseRecipientResponse"];
type ApiResponseRecipients = components["schemas"]["ApiResponseListRecipientResponse"];

const ACCOUNT_NUMBER_PATTERN = /^\d{3}-\d{6}-\d$/;

/** 최근에 보낸 계좌. 이체를 마치면 이 키를 갱신한다. */
export function recentRecipientsKey(customerId: string | null) {
  return ["recent-recipients", customerId] as const;
}

/**
 * 받는 계좌의 예금주. 계좌번호가 다 채워졌을 때만 조회한다.
 *
 * 결과를 계좌번호별로 따로 두기 때문에, 번호를 바꾼 뒤 늦게 도착한 이전 응답이 새 번호의 이름이 되지
 * 않는다. 서버가 조회 횟수를 제한하므로 스스로 다시 시도하지 않고, 같은 번호는 잠시 다시 묻지 않는다.
 */
export function useRecipient(accountNumber: string) {
  const customerId = useAuthStore((state) => state.customerId);
  return useQuery({
    queryKey: ["recipient", customerId, accountNumber],
    queryFn: async () => {
      const response = await apiClient.post<ApiResponseRecipient>("/transfers/recipient-lookups", {
        accountNumber,
      });
      return response.data.data as Recipient;
    },
    enabled: ACCOUNT_NUMBER_PATTERN.test(accountNumber),
    retry: false,
    staleTime: 60_000,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}

export function useRecentRecipients() {
  const customerId = useAuthStore((state) => state.customerId);
  return useQuery({
    queryKey: recentRecipientsKey(customerId),
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseRecipients>("/transfers/recent-recipients");
      return response.data.data ?? [];
    },
    enabled: !!customerId,
  });
}
