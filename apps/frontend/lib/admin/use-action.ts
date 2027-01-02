import { useRef, useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { actionErrorMessage } from "./errors";
import { useOperator } from "./operator";

/**
 * 상태를 바꾸는 요청 하나. 두 번 눌러도 한 번만 보내고, 성공이든 실패든 끝나면 화면의 자료를 다시 받는다.
 * 409이거나 응답이 끊겼을 때 낡은 상태를 보고 다시 누르지 않게 하기 위해서다.
 */
export function useAction<T = void>(
  send: (input: T) => Promise<unknown>,
  onDone?: () => void,
) {
  const queryClient = useQueryClient();
  const { refreshOperator } = useOperator();
  // state는 다음 그리기까지 바뀌지 않아 빠른 두 번 누름을 막지 못한다.
  const sending = useRef(false);
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function run(input: T) {
    if (sending.current) return;
    sending.current = true;
    setPending(true);
    setError(null);
    try {
      await send(input);
      onDone?.();
    } catch (e) {
      setError(actionErrorMessage(e));
      // 역할이 바뀌었을 수 있다. 버튼이 지금의 역할과 맞게 한다.
      refreshOperator();
    } finally {
      sending.current = false;
      setPending(false);
      void queryClient.invalidateQueries();
    }
  }

  return { run, pending, error };
}
