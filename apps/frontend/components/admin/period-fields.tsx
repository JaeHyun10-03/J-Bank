"use client";

import { COMPACT } from "@/components/admin/parts";
import { TextField } from "@/components/text-field";

/** 시작일과 끝일. 둘 다 그날을 포함한다(KST). */
export function PeriodFields({
  from,
  to,
  error,
  hint,
  onChange,
}: {
  from: string;
  to: string;
  error?: string | null;
  hint?: string;
  onChange: (period: { from?: string; to?: string }) => void;
}) {
  return (
    <>
      <TextField
        label="시작일"
        type="date"
        className={COMPACT}
        value={from}
        error={error}
        hint={hint}
        onChange={(e) => onChange({ from: e.target.value })}
      />
      <TextField
        label="끝일"
        type="date"
        className={COMPACT}
        value={to}
        onChange={(e) => onChange({ to: e.target.value })}
      />
    </>
  );
}
