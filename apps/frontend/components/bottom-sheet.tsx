"use client";

import { useEffect, useId, useRef, useState } from "react";
import { useDialogFocus } from "@/lib/use-dialog-focus";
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

  const handleKeyDown = useDialogFocus(panelRef, onClose);

  useEffect(() => {
    const id = requestAnimationFrame(() => setShown(true));
    return () => cancelAnimationFrame(id);
  }, []);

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
