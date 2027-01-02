"use client";

import { useState } from "react";
import { AdminButton, Details } from "@/components/admin/parts";
import { ConfirmDialog } from "@/components/admin/reason-dialog";
import { adminClient } from "@/lib/admin/client";
import { kst } from "@/lib/admin/format";
import { useOperator } from "@/lib/admin/operator";
import type { components } from "@/types/api";

type Request = components["schemas"]["AdminReleaseRequest"];

type Kind = "approve" | "reject" | "cancel";

/**
 * 해제 요청에 할 수 있는 일. 요청한 사람은 취소만, 다른 처리·관리자는 승인과 반려를 한다.
 * 창은 줄이 아니라 화면에 둔다. 그사이 다른 사람이 처리해 줄이 목록에서 사라져도 실패한 이유를 읽을 수 있다.
 */
export function useReleaseActions() {
  const { operator, canProcess } = useOperator();
  const [action, setAction] = useState<{ kind: Kind; request: Request } | null>(null);

  function buttons(request: Request) {
    if (!canProcess || request.status !== "PENDING") return null;
    const open = (kind: Kind) => () => setAction({ kind, request });
    return request.requestedBy === operator.operatorId ? (
      <AdminButton onClick={open("cancel")}>요청 취소</AdminButton>
    ) : (
      <div className="flex flex-wrap justify-end gap-[8px] lg:flex-nowrap lg:justify-start">
        <AdminButton onClick={open("reject")}>반려</AdminButton>
        <AdminButton variant="primary" onClick={open("approve")}>
          승인
        </AdminButton>
      </div>
    );
  }

  return {
    buttons,
    dialog: action ? <ReleaseDialog {...action} onClose={() => setAction(null)} /> : null,
  };
}

function ReleaseDialog({
  kind,
  request,
  onClose,
}: {
  kind: Kind;
  request: Request;
  onClose: () => void;
}) {
  const path = `/admin/release-requests/${request.releaseRequestId}`;
  const summary = (
    <Details
      rows={[
        ["계좌", request.accountNumber],
        ["소유자", request.customerName],
        ["요청", `${request.requestedByLoginId} · ${kst(request.requestedAt)}`],
        ["요청 사유", request.reason],
      ]}
    />
  );

  if (kind === "reject") {
    return (
      <ConfirmDialog
        title="해제를 반려할까요?"
        reasonLabel="반려 사유"
        confirmLabel="반려하기"
        send={(reason) => adminClient.post(`${path}/reject`, { reason })}
        onClose={onClose}
      >
        {summary}
      </ConfirmDialog>
    );
  }
  const approving = kind === "approve";
  return (
    <ConfirmDialog
      title={approving ? "해제를 승인할까요?" : "해제 요청을 취소할까요?"}
      confirmLabel={approving ? "승인하기" : "요청 취소하기"}
      send={() => adminClient.post(`${path}/${kind}`)}
      onClose={onClose}
    >
      {summary}
      {approving ? <p className="text-base text-ink">승인하면 바로 정상 계좌가 돼요.</p> : null}
    </ConfirmDialog>
  );
}
