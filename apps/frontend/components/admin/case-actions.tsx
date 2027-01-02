"use client";

import { useState } from "react";
import { AdminButton, Details } from "@/components/admin/parts";
import { ConfirmDialog } from "@/components/admin/reason-dialog";
import { adminClient } from "@/lib/admin/client";
import { kst, won } from "@/lib/admin/format";
import { FDS_RULE, label } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import type { components } from "@/types/api";

type Row = components["schemas"]["AdminSuspiciousTransaction"];
type Result = "CLEARED" | "CONFIRMED";

const RESULTS: [Result, string][] = [
  ["CLEARED", "정상 거래였어요"],
  ["CONFIRMED", "의심 거래로 확정해요"],
];

type Kind = "assign" | "conclude";

/** 미확인 건은 맡고, 맡은 건은 담당자나 관리자가 결론을 낸다. 창을 화면에 두는 이유는 useReleaseActions와 같다. */
export function useCaseActions() {
  const { operator, canProcess, canManage } = useOperator();
  const [action, setAction] = useState<{ kind: Kind; row: Row } | null>(null);

  function buttons(row: Row) {
    if (canProcess && row.status === "OPEN") {
      return <AdminButton onClick={() => setAction({ kind: "assign", row })}>맡기</AdminButton>;
    }
    const concludable = canManage || (canProcess && row.assignedTo === operator.operatorId);
    return row.status === "INVESTIGATING" && concludable ? (
      <AdminButton variant="primary" onClick={() => setAction({ kind: "conclude", row })}>
        결론 내기
      </AdminButton>
    ) : null;
  }

  return {
    buttons,
    dialog: action ? <CaseDialog {...action} onClose={() => setAction(null)} /> : null,
  };
}

function CaseDialog({ kind, row, onClose }: { kind: Kind; row: Row; onClose: () => void }) {
  const [result, setResult] = useState<Result>("CLEARED");
  const path = `/admin/suspicious-transactions/${row.suspiciousTransactionId}`;

  const summary = (
    <Details
      rows={[
        ["규칙", label(FDS_RULE, row.ruleType)],
        ["금액", won(row.amount)],
        ["계좌", row.accountNumber],
        ["탐지 시각", kst(row.detectedAt)],
      ]}
    />
  );

  if (kind === "assign") {
    return (
      <ConfirmDialog
        title="이 건을 맡을까요?"
        confirmLabel="맡기"
        send={() => adminClient.post(`${path}/assign`)}
        onClose={onClose}
      >
        {summary}
        <p className="break-keep text-base text-ink">맡은 뒤에는 담당자를 바꿀 수 없어요.</p>
      </ConfirmDialog>
    );
  }
  return (
    <ConfirmDialog
      title="결론을 내주세요"
      reasonLabel="처리 메모"
      reasonMax={500}
      confirmLabel="결론 저장"
      send={(memo) => adminClient.post(`${path}/conclude`, { result, memo })}
      onClose={onClose}
    >
      {summary}
      <fieldset className="flex flex-col gap-[4px]">
        <legend className="mb-[4px] text-sm font-medium text-sub">결론</legend>
        {RESULTS.map(([value, name]) => (
          <label key={value} className="flex min-h-[44px] items-center gap-[10px] text-base text-ink">
            <input
              type="radio"
              name="result"
              className="size-[20px] accent-brand"
              checked={result === value}
              onChange={() => setResult(value)}
            />
            {name}
          </label>
        ))}
      </fieldset>
      <p className="break-keep text-sm text-sub">
        결론은 다시 바꿀 수 없어요. 의심으로 확정해도 계좌는 저절로 정지되지 않아요. 필요하면 계좌 화면에서
        정지해주세요.
      </p>
    </ConfirmDialog>
  );
}
