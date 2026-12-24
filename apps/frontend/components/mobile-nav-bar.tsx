"use client";

import { ChevronLeft } from "lucide-react";

/** 화면 위쪽의 뒤로가기와 선택적 취소. 누르는 영역은 44px이다. */
export function MobileNavBar({
  onBack,
  backDisabled = false,
  onCancel,
  cancelLabel = "취소",
}: {
  onBack: () => void;
  /** 한 화면에서 단계만 바꾸는 곳은 요청을 보내는 동안 막는다. 늦은 응답이 바뀐 입력 위에 덮인다. */
  backDisabled?: boolean;
  onCancel?: () => void;
  cancelLabel?: string;
}) {
  return (
    <div className="flex min-h-[56px] w-full items-center justify-between px-[12px]">
      <button
        type="button"
        onClick={onBack}
        disabled={backDisabled}
        aria-label="뒤로가기"
        className="flex size-[44px] items-center justify-center rounded-control"
      >
        <ChevronLeft className="size-[24px] text-ink" strokeWidth={2} aria-hidden />
      </button>
      {onCancel ? (
        <button
          type="button"
          onClick={onCancel}
          className="min-h-[44px] rounded-control px-[12px] text-base font-medium text-sub"
        >
          {cancelLabel}
        </button>
      ) : null}
    </div>
  );
}
