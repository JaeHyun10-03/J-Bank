"use client";

import { useState } from "react";
import { AdminButton, Dialog, DialogActions } from "@/components/admin/parts";
import { ErrorText } from "@/components/screen-parts";
import { TextAreaField } from "@/components/text-field";
import { useAction } from "@/lib/admin/use-action";

/** 되돌리기 어려운 일을 하기 전에 무엇이 일어나는지 알리고 한 번 더 묻는 창. reasonLabel이 있으면 사유도 받는다. */
export function ConfirmDialog({
  title,
  children,
  reasonLabel,
  reasonMax = 200,
  confirmLabel,
  danger = false,
  disabled = false,
  send,
  onClose,
}: {
  title: string;
  children?: React.ReactNode;
  reasonLabel?: string;
  reasonMax?: number;
  confirmLabel: string;
  danger?: boolean;
  /** 아직 바꾼 것이 없어 보낼 수 없을 때. */
  disabled?: boolean;
  send: (reason: string) => Promise<unknown>;
  onClose: () => void;
}) {
  const [reason, setReason] = useState("");
  const { run, pending, error } = useAction<string>(send, onClose);
  const ready = !disabled && (!reasonLabel || reason.trim().length > 0);

  return (
    <Dialog title={title} onClose={onClose} busy={pending}>
      <form
        noValidate
        className="flex flex-col gap-[20px]"
        onSubmit={(e) => {
          e.preventDefault();
          if (ready) void run(reason.trim());
        }}
      >
        {children}
        {reasonLabel ? (
          <TextAreaField
            autoFocus
            label={reasonLabel}
            maxLength={reasonMax}
            value={reason}
            className="text-base"
            onChange={(e) => setReason(e.target.value)}
          />
        ) : null}
        <ErrorText>{error}</ErrorText>
        <DialogActions>
          <AdminButton disabled={pending} onClick={onClose}>
            닫기
          </AdminButton>
          <AdminButton type="submit" variant={danger ? "danger" : "primary"} disabled={pending || !ready}>
            {confirmLabel}
          </AdminButton>
        </DialogActions>
      </form>
    </Dialog>
  );
}
