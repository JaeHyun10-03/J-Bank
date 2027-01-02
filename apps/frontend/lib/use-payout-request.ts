import { useRef, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { contractsKey, type ApiResponsePayout, type Payout } from "@/lib/contracts";
import { moneyErrorMessage, UNRESOLVED_NOTICE, useMoneyRequest } from "@/lib/money-request";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";

/** 계약의 돈을 받는 요청. 두 번 눌러도 한 번만 보내고, 결과를 모르면 같은 키로 이어 간다. */
export function usePayoutRequest(path: string, body: object) {
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const refreshAfterTransfer = useRefreshAfterTransfer(queryClient);
  const { send, onScreen, hasUnresolved } = useMoneyRequest({ kind: path, ...body });
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [result, setResult] = useState<{ payout: Payout; resumed: boolean } | null>(null);

  /** 거절되면 서버의 오류 코드를 돌려준다. */
  async function submit(): Promise<string | undefined> {
    if (submittingRef.current) return undefined;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const { response, left, resumed } = await send((config) =>
        apiClient.post<ApiResponsePayout>(path, body, config),
      );
      refreshAfterTransfer();
      queryClient.invalidateQueries({ queryKey: contractsKey(customerId) });
      if (!left) setResult({ payout: response.data.data ?? {}, resumed });
      return undefined;
    } catch (error) {
      setErrorMessage(moneyErrorMessage(error));
      return getApiError(error)?.code;
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  return {
    submit,
    submitting,
    result,
    onScreen,
    /** 버튼 위에 보일 안내. 앞서 결과를 모르게 된 같은 요청이 있으면 누르기 전에 알린다. */
    notice: errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null),
  };
}
