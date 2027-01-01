"use client";

import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import {
  AdminButton,
  Card,
  DataTable,
  Dialog,
  DialogActions,
  PageTitle,
  QueryView,
  StatusBadge,
} from "@/components/admin/parts";
import { ConfirmDialog } from "@/components/admin/reason-dialog";
import { ErrorText } from "@/components/screen-parts";
import { SelectField, TextField } from "@/components/text-field";
import { adminClient } from "@/lib/admin/client";
import { kst } from "@/lib/admin/format";
import { ROLE, type Role } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { PASSWORD_HINT, passwordProblem } from "@/lib/admin/password-rule";
import { getData } from "@/lib/admin/queries";
import { useAction } from "@/lib/admin/use-action";
import type { components } from "@/types/api";

type Row = Required<components["schemas"]["OperatorResponse"]>;
type Action = { kind: "create" } | { kind: "role" | "status" | "reset"; target: Row };

/** 체험 역할은 만들거나 줄 수 없다. */
const ROLES: [Role, string][] = [
  ["VIEWER", "조회 — 보기만 해요"],
  ["PROCESSOR", "처리 — 계좌 정지·해제와 이상거래를 처리해요"],
  ["ADMIN", "관리자 — 처리에 더해 운영자를 관리해요"],
];

export default function AdminOperatorsPage() {
  const { operator, canManage } = useOperator();
  const [action, setAction] = useState<Action | null>(null);
  const query = useQuery({
    queryKey: ["operators"],
    queryFn: () => getData<Row[]>("/admin/operators"),
    enabled: canManage,
  });
  const close = () => setAction(null);

  if (!canManage) {
    return <PageTitle description="관리자만 볼 수 있어요.">운영자</PageTitle>;
  }
  return (
    <>
      <PageTitle
        actions={
          <AdminButton variant="primary" onClick={() => setAction({ kind: "create" })}>
            운영자 추가
          </AdminButton>
        }
      >
        운영자
      </PageTitle>
      <Card>
        <QueryView query={query}>
          {query.data ? (
            <DataTable
              caption="운영자 목록"
              rows={query.data}
              rowKey={(row) => row.operatorId}
              empty="운영자가 없어요."
              columns={[
                { title: "번호", cell: (row) => row.operatorId },
                { title: "아이디", cell: (row) => row.loginId },
                { title: "역할", cell: (row) => <span className="whitespace-nowrap">{ROLE[row.role]}</span> },
                {
                  title: "상태",
                  cell: (row) => (
                    <StatusBadge value={row.status}>
                      {row.status === "ACTIVE" ? "사용 중" : "중지"}
                    </StatusBadge>
                  ),
                },
                {
                  title: "임시 비밀번호",
                  cell: (row) => (row.passwordChangeRequired ? "바꾸기 전" : "-"),
                },
                { title: "추가한 날", cell: (row) => kst(row.createdAt) },
                {
                  title: "할 일",
                  cell: (row) =>
                    row.operatorId === operator.operatorId ? (
                      "나"
                    ) : row.role === "DEMO" ? (
                      "-"
                    ) : (
                      <div className="flex flex-wrap justify-end gap-[8px] lg:justify-start">
                        <AdminButton onClick={() => setAction({ kind: "role", target: row })}>
                          역할 변경
                        </AdminButton>
                        <AdminButton onClick={() => setAction({ kind: "reset", target: row })}>
                          비밀번호 초기화
                        </AdminButton>
                        <AdminButton onClick={() => setAction({ kind: "status", target: row })}>
                          {row.status === "ACTIVE" ? "중지" : "다시 사용"}
                        </AdminButton>
                      </div>
                    ),
                },
              ]}
            />
          ) : null}
        </QueryView>
      </Card>

      {action?.kind === "create" ? <CreateDialog onClose={close} /> : null}
      {action?.kind === "role" ? <RoleDialog target={action.target} onClose={close} /> : null}
      {action?.kind === "reset" ? <ResetDialog target={action.target} onClose={close} /> : null}
      {action?.kind === "status" ? <StatusDialog target={action.target} onClose={close} /> : null}
    </>
  );
}

function RoleSelect({ value, onChange }: { value: Role; onChange: (role: Role) => void }) {
  return (
    <SelectField
      label="역할"
      className="text-base"
      value={value}
      onChange={(e) => onChange(e.target.value as Role)}
    >
      {ROLES.map(([role, name]) => (
        <option key={role} value={role}>
          {name}
        </option>
      ))}
    </SelectField>
  );
}

function CreateDialog({ onClose }: { onClose: () => void }) {
  const [loginId, setLoginId] = useState("");
  const [role, setRole] = useState<Role>("VIEWER");
  const [temporaryPassword, setTemporaryPassword] = useState("");
  const [problem, setProblem] = useState<string | null>(null);
  const { run, pending, error } = useAction(
    () =>
      adminClient.post("/admin/operators", { loginId: loginId.trim(), role, temporaryPassword }),
    onClose,
  );

  return (
    <Dialog title="운영자 추가" onClose={onClose} busy={pending}>
      <form
        noValidate
        className="flex flex-col gap-[16px]"
        onSubmit={(e) => {
          e.preventDefault();
          const found = passwordProblem(temporaryPassword);
          setProblem(found);
          if (!found && loginId.trim()) void run();
        }}
      >
        <TextField
          autoFocus
          label="아이디"
          maxLength={50}
          autoComplete="off"
          className="text-base"
          value={loginId}
          onChange={(e) => setLoginId(e.target.value)}
        />
        <RoleSelect value={role} onChange={setRole} />
        <PasswordField
          label="임시 비밀번호"
          value={temporaryPassword}
          problem={problem}
          onChange={setTemporaryPassword}
        />
        <p className="break-keep text-sm text-sub">
          처음 로그인하면 비밀번호를 바꿔야 다른 기능을 쓸 수 있어요.
        </p>
        <ErrorText>{error}</ErrorText>
        <DialogActions>
          <AdminButton disabled={pending} onClick={onClose}>
            닫기
          </AdminButton>
          <AdminButton type="submit" variant="primary" disabled={pending || !loginId.trim()}>
            추가하기
          </AdminButton>
        </DialogActions>
      </form>
    </Dialog>
  );
}

function PasswordField({
  label,
  value,
  problem,
  onChange,
}: {
  label: string;
  value: string;
  problem: string | null;
  onChange: (value: string) => void;
}) {
  return (
    <TextField
      label={label}
      type="password"
      autoComplete="new-password"
      className="text-base"
      hint={PASSWORD_HINT}
      error={problem}
      value={value}
      onChange={(e) => onChange(e.target.value)}
    />
  );
}

function RoleDialog({ target, onClose }: { target: Row; onClose: () => void }) {
  const [role, setRole] = useState<Role>(target.role);
  return (
    <ConfirmDialog
      title={`${target.loginId}의 역할을 바꿀까요?`}
      confirmLabel="역할 바꾸기"
      disabled={role === target.role}
      send={() => adminClient.patch(`/admin/operators/${target.operatorId}/role`, { role })}
      onClose={onClose}
    >
      <RoleSelect value={role} onChange={setRole} />
      <p className="text-base text-ink">다음 요청부터 바로 적용돼요.</p>
    </ConfirmDialog>
  );
}

function StatusDialog({ target, onClose }: { target: Row; onClose: () => void }) {
  const stopping = target.status === "ACTIVE";
  return (
    <ConfirmDialog
      title={stopping ? `${target.loginId}의 사용을 중지할까요?` : `${target.loginId}을(를) 다시 쓰게 할까요?`}
      confirmLabel={stopping ? "중지하기" : "다시 사용하기"}
      danger={stopping}
      send={() =>
        adminClient.patch(`/admin/operators/${target.operatorId}/status`, {
          status: stopping ? "DISABLED" : "ACTIVE",
        })
      }
      onClose={onClose}
    >
      <p className="break-keep text-base text-ink">
        {stopping
          ? "지금 로그인돼 있어도 바로 쓸 수 없게 돼요."
          : "예전 로그인은 되살아나지 않아요. 다시 로그인해야 해요."}
      </p>
    </ConfirmDialog>
  );
}

function ResetDialog({ target, onClose }: { target: Row; onClose: () => void }) {
  const [temporaryPassword, setTemporaryPassword] = useState("");
  const [problem, setProblem] = useState<string | null>(null);
  const { run, pending, error } = useAction(
    () =>
      adminClient.post(`/admin/operators/${target.operatorId}/password-reset`, { temporaryPassword }),
    onClose,
  );
  return (
    <Dialog title={`${target.loginId}의 비밀번호를 초기화할까요?`} onClose={onClose} busy={pending}>
      <form
        noValidate
        className="flex flex-col gap-[16px]"
        onSubmit={(e) => {
          e.preventDefault();
          const found = passwordProblem(temporaryPassword);
          setProblem(found);
          if (!found) void run();
        }}
      >
        <PasswordField
          label="새 임시 비밀번호"
          value={temporaryPassword}
          problem={problem}
          onChange={setTemporaryPassword}
        />
        <p className="break-keep text-base text-ink">
          지금 로그인은 모두 끊기고, 잠겨 있었다면 풀려요. 다음 로그인 때 비밀번호를 바꿔야 해요.
        </p>
        <ErrorText>{error}</ErrorText>
        <DialogActions>
          <AdminButton disabled={pending} onClick={onClose}>
            닫기
          </AdminButton>
          <AdminButton type="submit" variant="danger" disabled={pending}>
            초기화하기
          </AdminButton>
        </DialogActions>
      </form>
    </Dialog>
  );
}
