"use client";

import { useEffect, useId, useRef, useState } from "react";
import { cn } from "@/lib/utils";

/**
 * 아래에서 올라오는 창. 열려 있는 동안 키보드 초점이 뒤 화면으로 나가지 않고, Esc나 바깥을 누르면
 * 닫히며 열기 전 위치로 초점이 돌아간다.
 */
export function BottomSheet({
  title,
  onClose,
  children,
}: {
  title: string;
  onClose: () => void;
  children: React.ReactNode;
}) {
  const [shown, setShown] = useState(false);
  const panelRef = useRef<HTMLDivElement>(null);
  const titleId = useId();

  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null;
    const id = requestAnimationFrame(() => setShown(true));
    // 안에서 이미 초점을 가져간 입력칸(autoFocus)이 있으면 그대로 둔다.
    if (!panelRef.current?.contains(document.activeElement)) panelRef.current?.focus();
    return () => {
      cancelAnimationFrame(id);
      opener?.focus?.();
    };
  }, []);

  function handleKeyDown(e: React.KeyboardEvent) {
    if (e.key === "Escape") {
      onClose();
      return;
    }
    if (e.key !== "Tab" || !panelRef.current) return;
    const items = panelRef.current.querySelectorAll<HTMLElement>(
      "button:not(:disabled), input:not(:disabled), select:not(:disabled), a[href]",
    );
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
  }

  return (
    <div className="fixed inset-0 z-50 flex items-end justify-center">
      <div
        className={cn(
          "absolute inset-0 bg-black/40 transition-opacity duration-200 ease-out",
          !shown && "opacity-0",
        )}
        onClick={onClose}
      />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        onKeyDown={handleKeyDown}
        className={cn(
          "relative flex max-h-[90dvh] w-full max-w-[430px] flex-col gap-[20px] overflow-y-auto rounded-t-[24px] bg-white px-[24px] pb-[32px] pt-[28px] outline-none transition-transform duration-200 ease-out",
          !shown && "translate-y-full",
        )}
      >
        <h2 id={titleId} className="text-xl font-bold text-ink">
          {title}
        </h2>
        {children}
      </div>
    </div>
  );
}
