"use client";

import { AmountKeypad } from "@/components/amount-keypad";
import { AppButton } from "@/components/app-button";
import { ErrorText, ScreenTitle } from "@/components/screen-parts";
import { appendAmountDigit, formatWon, removeLastAmountDigit } from "@/lib/format";

const CHIPS = [
  { label: "+1만", delta: 10_000 },
  { label: "+10만", delta: 100_000 },
  { label: "+100만", delta: 1_000_000 },
];
const MAX_AMOUNT = 999_999_999_999;

/** 금액을 정하는 단계. 입출금·송금·예약이체·상품 가입이 함께 쓴다. */
export function AmountForm({
  title,
  description,
  amount,
  onChange,
  limit,
  limitMessage = "출금 가능 금액을 초과했습니다",
  min = 1,
  chips = false,
  error,
  submitLabel = "다음",
  submitting = false,
  onSubmit,
}: {
  title: React.ReactNode;
  description?: React.ReactNode;
  /** 숫자만 이어진 문자열. 빈 값은 "0"이다. */
  amount: string;
  onChange: (amount: string) => void;
  /** 이보다 크면 넘어갈 수 없다. undefined면 제한이 없고, 아직 모르면 null이다. */
  limit?: number | null;
  limitMessage?: string;
  min?: number;
  chips?: boolean;
  error?: string | null;
  submitLabel?: string;
  submitting?: boolean;
  onSubmit: () => void;
}) {
  const value = Number(amount);
  const over = typeof limit === "number" && value > limit;
  const ready = value >= Math.max(min, 1) && !over && limit !== null && !submitting;
  // 화면은 원 단위로만 다룬다. 이자처럼 원 아래가 남은 잔액은 버린다.
  const ceiling = typeof limit === "number" ? Math.floor(limit) : MAX_AMOUNT;

  return (
    <div className="flex w-full flex-1 flex-col">
      <ScreenTitle description={description} className="pb-[12px]">
        {title}
      </ScreenTitle>
      <div className="w-full px-[24px] pb-[16px]">
        <p aria-live="polite" className="text-3xl font-bold text-ink [overflow-wrap:anywhere]">
          {formatWon(value)}
        </p>
        <ErrorText className="mt-[8px]">{over ? limitMessage : error}</ErrorText>
      </div>
      <div className="sticky bottom-0 z-10 mt-auto w-full bg-white pb-[24px] pt-[8px]">
        {chips ? (
          <div className="flex w-full flex-wrap gap-[8px] px-[24px] pb-[8px]">
            {CHIPS.map((chip) => (
              <Chip
                key={chip.label}
                onClick={() => onChange(String(Math.min(value + chip.delta, ceiling)))}
              >
                {chip.label}
              </Chip>
            ))}
            {typeof limit === "number" ? (
              <Chip onClick={() => onChange(String(ceiling))}>전액</Chip>
            ) : null}
          </div>
        ) : null}
        <AmountKeypad
          onDigit={(d) => onChange(appendAmountDigit(amount, d))}
          onBackspace={() => onChange(removeLastAmountDigit(amount))}
        />
        <div className="w-full px-[24px] pt-[8px]">
          <AppButton disabled={!ready} onClick={onSubmit}>
            {submitLabel}
          </AppButton>
        </div>
      </div>
    </div>
  );
}

function Chip({ onClick, children }: { onClick: () => void; children: React.ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className="min-h-[44px] flex-1 whitespace-nowrap rounded-control bg-page px-[8px] text-sm font-semibold text-ink"
    >
      {children}
    </button>
  );
}
