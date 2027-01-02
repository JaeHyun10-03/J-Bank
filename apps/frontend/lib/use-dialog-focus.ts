import { useEffect, useState, type KeyboardEvent, type RefObject } from "react";

const FOCUSABLE =
  "button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), a[href]";

/**
 * 떠 있는 창의 키보드 동작. 열리면 창 안으로 초점을 옮기고, 열려 있는 동안 뒤 화면으로 나가지 않게 하며,
 * 닫히면 열기 전 위치로 돌려준다. 돌려주는 함수를 창의 onKeyDown에 건다.
 */
export function useDialogFocus(panelRef: RefObject<HTMLElement>, onClose: () => void) {
  // 그리는 동안 읽는다. 효과가 실행될 때는 창 안의 입력칸(autoFocus)이 이미 초점을 가져간 뒤다.
  const [opener] = useState(() => document.activeElement as HTMLElement | null);

  useEffect(() => {
    // 안에서 이미 초점을 가져간 입력칸(autoFocus)이 있으면 그대로 둔다.
    if (!panelRef.current?.contains(document.activeElement)) panelRef.current?.focus();
    return () => opener?.focus?.();
  }, [panelRef, opener]);

  return function handleKeyDown(e: KeyboardEvent) {
    if (e.key === "Escape") {
      onClose();
      return;
    }
    if (e.key !== "Tab" || !panelRef.current) return;
    const items = panelRef.current.querySelectorAll<HTMLElement>(FOCUSABLE);
    if (items.length === 0) {
      e.preventDefault();
      return;
    }
    const first = items[0];
    const last = items[items.length - 1];
    const now = document.activeElement;
    if (e.shiftKey && (now === first || now === panelRef.current)) {
      e.preventDefault();
      last.focus();
    } else if (!e.shiftKey && now === last) {
      e.preventDefault();
      first.focus();
    }
  };
}
