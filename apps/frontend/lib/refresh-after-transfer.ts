import { useCallback } from "react";
import type { QueryClient } from "@tanstack/react-query";
import { useAuthStore } from "@/lib/auth-store";
import { myAccountsKey } from "@/lib/my-accounts";
import { recentRecipientsKey } from "@/lib/recipients";

/**
 * 돈이 움직인 뒤 잔액·내역·최근 보낸 계좌를 다시 받아 온다. 내 계좌끼리 옮길 수 있어 계좌를 가리지 않는다.
 *
 * accountId를 모르면(계약의 지급은 계좌번호만 안다) 모든 계좌의 잔액을 다시 받는다.
 */
export function useRefreshAfterTransfer(queryClient: QueryClient) {
  const customerId = useAuthStore((state) => state.customerId);
  return useCallback(
    (accountId?: string) => {
      queryClient.invalidateQueries({ 
        queryKey: accountId ? ["account-balance", accountId] : ["account-balance"],
      });
      queryClient.invalidateQueries({ queryKey: ["transactions"] });
      queryClient.invalidateQueries({ queryKey: myAccountsKey(customerId) });
      queryClient.invalidateQueries({ queryKey: recentRecipientsKey(customerId) });
    },
    [queryClient, customerId],
  );
}
