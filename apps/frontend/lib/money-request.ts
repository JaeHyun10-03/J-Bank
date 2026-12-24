import { useRef } from "react";
import { getApiError } from "@/lib/api-error";
import { resolveDomainError } from "@/lib/domain-error-map";

/**
 * 돈이 움직이는 요청의 멱등키. 같은 내용이면 버튼을 다시 눌러도 같은 키를 쓴다.
 *
 * 응답이 도중에 끊기면 화면은 처리됐는지 알 수 없다. 누를 때마다 새 키를 만들면 그때 다시 누른 이체가
 * 두 번 나간다. 내용이 바뀌면 다른 요청이므로 새 키를 쓴다. 화면을 새로 열어도 새 키다.
 */
export function useIdempotencyKey(payload: unknown): string {
  const ref = useRef({ payload: "", key: "" });
  const serialized = JSON.stringify(payload);
  if (!ref.current.key || ref.current.payload !== serialized) {
    ref.current = { payload: serialized, key: crypto.randomUUID() };
  }
  return ref.current.key;
}

export function withIdempotencyKey(key: string) {
  return { headers: { "Idempotency-Key": key } };
}

/** 서버가 이유를 알려주지 않은 실패(응답 없음·게이트웨이 오류)는 처리됐을 수도 있으므로 실패라고 단정하지 않는다. */
export function moneyErrorMessage(error: unknown): string {
  const apiError = getApiError(error);
  if (!apiError?.code) {
    return "처리 결과를 확인하지 못했습니다. 다시 눌러도 같은 거래는 한 번만 처리됩니다.";
  }
  return resolveDomainError(apiError).message;
}
