import { useRef } from "react";
import type { AxiosRequestConfig } from "axios";
import { getApiError } from "@/lib/api-error";
import { resolveDomainError } from "@/lib/domain-error-map";

/** 보낸 요청의 내용과 멱등키. 결과를 모르게 됐을 때 같은 키로 이어 가려고 함께 들고 다닌다. */
export type SentRequest = { payload: string; key: string };

/**
 * 보냈지만 결과를 모르는 요청(내용 → 멱등키). 뒤로 갔다가 같은 내용으로 다시 와도 같은 키를 쓰게 화면
 * 밖에 둔다. 계좌번호가 들어 있어 브라우저 저장소에는 남기지 않으므로 새로고침하면 사라진다.
 */
const unresolved = new Map<string, string>();

export function rememberUnresolved(sent: SentRequest) {
  unresolved.set(sent.payload, sent.key);
}

export function forgetUnresolved(sent: SentRequest) {
  unresolved.delete(sent.payload);
}

/** 로그아웃할 때 다음 사람에게 남기지 않는다. */
export function clearUnresolved() {
  unresolved.clear();
}

/** 결과를 모르는 같은 요청이 있을 때 버튼을 누르기 전에 보이는 안내. */
export const UNRESOLVED_NOTICE =
  "앞서 결과를 확인하지 못한 같은 요청이 있어요. 다시 누르면 그 요청을 이어서 처리하고, 두 번 처리하지 않아요.";

/**
 * 돈이 움직이는 요청을 멱등키와 함께 보낸다. 같은 내용이면 버튼을 다시 눌러도 같은 키를 쓴다.
 *
 * 응답이 도중에 끊기면 화면은 처리됐는지 알 수 없다. 누를 때마다 새 키를 만들면 그때 다시 누른 이체가
 * 두 번 나간다. 내용이 바뀌거나 서버의 결과를 받은 뒤에는 다른 요청이므로 새 키를 쓴다.
 *
 * @param payload 요청을 구분하는 내용. 본문에 없는 것(주소의 계좌 등)도 함께 넣는다
 */
export function useMoneyRequest(payload: unknown) {
  const serialized = JSON.stringify(payload);
  const ref = useRef<SentRequest>({ payload: "", key: "" });

  async function send<T>(post: (config: AxiosRequestConfig) => Promise<T>) {
    if (!ref.current.key || ref.current.payload !== serialized) {
      ref.current = {
        payload: serialized,
        key: unresolved.get(serialized) ?? crypto.randomUUID(),
      };
    }
    const sent = ref.current;
    const wasUnresolved = unresolved.has(serialized);
    // 응답을 기다리는 동안 화면을 떠나도 키가 남도록 보내기 전에 기억한다.
    rememberUnresolved(sent);
    try {
      const response = await post({ headers: { "Idempotency-Key": sent.key } });
      forgetUnresolved(sent);
      ref.current = { payload: "", key: "" };
      return { response, sent };
    } catch (error) {
      // 이번 요청은 거절됐어도 앞서 끊긴 요청의 결과는 여전히 모를 수 있다(429 등).
      if (getApiError(error)?.code && !wasUnresolved) forgetUnresolved(sent);
      throw error;
    }
  }

  return { send, hasUnresolved: unresolved.has(serialized) };
}

/** 서버가 이유를 알려주지 않은 실패(응답 없음·게이트웨이 오류)는 처리됐을 수도 있으므로 실패라고 단정하지 않는다. */
export function moneyErrorMessage(error: unknown): string {
  const apiError = getApiError(error);
  if (!apiError?.code) {
    return "처리 결과를 확인하지 못했습니다. 다시 눌러도 같은 거래는 한 번만 처리됩니다.";
  }
  return resolveDomainError(apiError).message;
}

/** 같은 키로 이어 갔더니 앞선 이체가 이미 취소돼 있을 때. */
export const CANCELLED_TRANSFER_MESSAGE =
  "앞서 요청한 이체는 취소됐어요. 돈은 빠져나가지 않았어요. 다시 누르면 새로 보내요.";
