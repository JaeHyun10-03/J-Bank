import { useEffect, useRef } from "react";
import { AxiosError, type AxiosRequestConfig } from "axios";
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

/** 그사이 같은 내용의 다른 요청이 기억됐다면 그 키는 건드리지 않는다. */
export function forgetUnresolved(sent: SentRequest) {
  if (unresolved.get(sent.payload) === sent.key) unresolved.delete(sent.payload);
}

/** 로그아웃할 때 다음 사람에게 남기지 않는다. */
export function clearUnresolved() {
  unresolved.clear();
}

/** 결과를 모르는 같은 요청이 있을 때 버튼을 누르기 전에 보이는 안내. */
export const UNRESOLVED_NOTICE =
  "앞서 결과를 확인하지 못한 같은 요청이 있어요. 다시 누르면 그 요청을 이어서 처리하고, 두 번 처리하지 않아요.";

/** 이어 간 요청의 완료 화면에 보이는 안내. 새로 한 번 더 보낸 것으로 오해하지 않게 한다. */
export const RESUMED_NOTE = "앞서 결과를 확인하지 못했던 요청이에요. 한 번만 처리했어요.";

/**
 * 사용자가 아직 이 화면에 있는지. 떠난 뒤 늦게 온 응답은 보여줄 곳이 없으므로 저장소를 바꾸거나 화면을
 * 옮기지 않는다. 버튼으로 나갈 때는 이동이 끝나기를 기다리지 않고 바로 false로 바꾼다. 나가지 못하고
 * 화면이 남을 수도 있으므로(돌아갈 기록이 없을 때) 요청을 보낼 때는 다시 true로 바꾼다.
 */
export function useOnScreen() {
  const ref = useRef(true);
  useEffect(() => {
    ref.current = true;
    // 브라우저 뒤로가기는 주소가 먼저 바뀌고 화면은 나중에 사라진다. 바로 돌아오면 화면이 그대로 남는다.
    const { pathname } = window.location;
    const onPopState = () => {
      ref.current = window.location.pathname === pathname;
    };
    window.addEventListener("popstate", onPopState);
    return () => {
      window.removeEventListener("popstate", onPopState);
      ref.current = false;
    };
  }, []);
  return ref;
}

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
  const onScreen = useOnScreen();

  async function send<T>(post: (config: AxiosRequestConfig) => Promise<T>) {
    if (!ref.current.key || ref.current.payload !== serialized) {
      ref.current = {
        payload: serialized,
        key: unresolved.get(serialized) ?? crypto.randomUUID(),
      };
    }
    const sent = ref.current;
    onScreen.current = true;
    const wasUnresolved = unresolved.has(serialized);
    // 응답을 기다리는 동안 화면을 떠나도 키가 남도록 보내기 전에 기억한다.
    rememberUnresolved(sent);
    try {
      const response = await post({ headers: { "Idempotency-Key": sent.key } });
      // 응답이 오기 전에 사용자가 떠났으면 결과를 못 봤으므로 키를 남겨 둔다.
      const left = !onScreen.current;
      if (!left) {
        forgetUnresolved(sent);
        ref.current = { payload: "", key: "" };
      }
      return { response, sent, left, resumed: wasUnresolved };
    } catch (error) {
      // 이번 요청은 거절됐어도 앞서 끊긴 요청의 결과는 여전히 모를 수 있다(429 등). 떠난 뒤의 거절도 고객이
      // 보지 못했고, 그사이 같은 키로 다시 보냈을 수 있어 남긴다.
      if (!isOutcomeUnknown(error) && !wasUnresolved && onScreen.current) forgetUnresolved(sent);
      throw error;
    }
  }

  return { send, onScreen, hasUnresolved: unresolved.has(serialized) };
}

/**
 * 처리됐는지 알 수 없는 실패(응답 없음·게이트웨이 오류·서버 오류). 서버는 커밋 결과를 확인하지 못한 오류도
 * 500으로 답하므로 오류 코드가 있어도 거절로 보지 않는다.
 */
export function isOutcomeUnknown(error: unknown): boolean {
  if (!getApiError(error)?.code) return true;
  return error instanceof AxiosError && (error.response?.status ?? 0) >= 500;
}

/** 결과를 모르는 실패를 "처리하지 못했다"고 단정하지 않는다. 서버가 이유를 알려줬으면(503 등) 그 이유를 보인다. */
export function moneyErrorMessage(error: unknown): string {
  const apiError = getApiError(error);
  if (!apiError?.code || apiError.code === "COMMON_006_INTERNAL_ERROR") {
    return "처리 결과를 확인하지 못했습니다. 다시 눌러도 같은 거래는 한 번만 처리됩니다.";
  }
  return resolveDomainError(apiError).message;
}

/** 같은 키로 이어 갔더니 앞선 이체가 이미 취소돼 있을 때. */
export const CANCELLED_TRANSFER_MESSAGE =
  "앞서 요청한 이체는 취소됐어요. 돈은 빠져나가지 않았어요. 다시 누르면 새로 보내요.";
