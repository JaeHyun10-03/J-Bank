"use client";

import { useState } from "react";
import { AppButton } from "@/components/app-button";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { SelectField, TextField } from "@/components/text-field";
import {
  CLOSED_DAY_NOTICE,
  firstDueDate,
  formatDate,
  startDateRange,
  type RepeatType,
} from "@/lib/scheduled-transfers";
import { cn } from "@/lib/utils";

export type Schedule = {
  repeatType: RepeatType;
  startDate: string;
  dayOfMonth: number;
  endDate: string;
};

const REPEATS: { value: RepeatType; label: string }[] = [
  { value: "ONCE", label: "한 번만" },
  { value: "MONTHLY", label: "매달" },
];

/** 언제 보낼지 정하는 단계. 날짜 규칙은 서버가 다시 검사한다. */
export function ScheduleForm({
  initial,
  onNext,
}: {
  initial: Schedule | null;
  onNext: (schedule: Schedule) => void;
}) {
  const [{ min, max }] = useState(() => startDateRange());
  const [repeatType, setRepeatType] = useState<RepeatType>(initial?.repeatType ?? "ONCE");
  const [startDate, setStartDate] = useState(initial?.startDate ?? min);
  const [dayOfMonth, setDayOfMonth] = useState(initial?.dayOfMonth ?? Number(min.slice(8)));
  const [endDate, setEndDate] = useState(initial?.endDate ?? "");

  const monthly = repeatType === "MONTHLY";
  const startError =
    !startDate || startDate < min || startDate > max
      ? "내일부터 1년 안에서 골라주세요."
      : undefined;
  const first = startError ? null : firstDueDate(repeatType, startDate, dayOfMonth);
  const endError =
    monthly && endDate && first && endDate < first
      ? `첫 실행일(${formatDate(first)})보다 빨라요.`
      : undefined;
  const ready = !startError && !endError;

  return (
    <form
      noValidate
      onSubmit={(e) => {
        e.preventDefault();
        if (ready) onNext({ repeatType, startDate, dayOfMonth, endDate: monthly ? endDate : "" });
      }}
      className="flex w-full flex-1 flex-col"
    >
      <ScreenTitle description={CLOSED_DAY_NOTICE}>언제 보낼까요?</ScreenTitle>
      <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
        <fieldset className="flex w-full gap-[8px]">
          <legend className="sr-only">반복</legend>
          {REPEATS.map(({ value, label }) => (
            <label
              key={value}
              className={cn(
                "flex min-h-[56px] flex-1 cursor-pointer items-center justify-center gap-[8px] rounded-control border px-[12px] text-lg has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-point",
                repeatType === value
                  ? "border-point font-semibold text-point"
                  : "border-line text-sub",
              )}
            >
              <input
                type="radio"
                name="repeatType"
                value={value}
                checked={repeatType === value}
                onChange={() => setRepeatType(value)}
                className="size-[18px] accent-point"
              />
              {label}
            </label>
          ))}
        </fieldset>
        <TextField
          label={monthly ? "시작일" : "보낼 날"}
          type="date"
          min={min}
          max={max}
          value={startDate}
          error={startError}
          onChange={(e) => setStartDate(e.target.value)}
        />
        {monthly ? (
          <>
            <SelectField
              label="매달 보낼 날"
              value={dayOfMonth}
              hint={dayOfMonth > 28 ? "그 날이 없는 달에는 말일에 보내요." : undefined}
              onChange={(e) => setDayOfMonth(Number(e.target.value))}
            >
              {Array.from({ length: 31 }, (_, i) => i + 1).map((day) => (
                <option key={day} value={day}>
                  {day}일
                </option>
              ))}
            </SelectField>
            <TextField
              label="종료일(선택)"
              type="date"
              min={first ?? min}
              value={endDate}
              error={endError}
              hint="비워두면 취소할 때까지 매달 보내요."
              onChange={(e) => setEndDate(e.target.value)}
            />
          </>
        ) : null}
        {first && ready ? (
          <p className="text-base text-sub">
            첫 실행일 <span className="font-semibold text-ink">{formatDate(first)}</span>
          </p>
        ) : (
          <ErrorText>날짜를 다시 확인해주세요.</ErrorText>
        )}
      </div>
      <BottomActions>
        <AppButton type="submit" disabled={!ready}>
          다음
        </AppButton>
      </BottomActions>
    </form>
  );
}
