"use client";

import { useState } from "react";
import { useParams } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import {
  AdminButton,
  Card,
  DataTable,
  Details,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { ConfirmDialog } from "@/components/admin/reason-dialog";
import { useReleaseActions } from "@/components/admin/release-actions";
import { adminClient } from "@/lib/admin/client";
import { kst, won } from "@/lib/admin/format";
import {
  ACCOUNT_STATUS,
  label,
  RELEASE_STATUS,
  TRANSACTION_STATUS,
  TRANSACTION_TYPE,
} from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { getData, useCursorList } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Schemas = components["schemas"];
type Account = Schemas["AdminAccountDetail"];
type Transaction = Schemas["AdminTransaction"];
type Action = "suspend" | "dormant" | "release";

export default function AdminAccountPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const { canProcess } = useOperator();
  const [action, setAction] = useState<Action | null>(null);
  const releaseActions = useReleaseActions();
  const path = `/admin/accounts/${encodeURIComponent(accountId)}`;
  const query = useQuery({
    queryKey: ["account", accountId],
    queryFn: () => getData<Account>(path),
  });
  const transactions = useCursorList<Transaction>(["account-transactions", accountId], (cursor) =>
    getData<Schemas["CursorPageAdminTransaction"]>(`${path}/transactions`, { cursor }),
  );
  const account = query.data;
  const release = account?.latestReleaseRequest;
  const waiting = release?.status === "PENDING";
  const blocked = account?.status === "SUSPENDED" || account?.status === "DORMANT";

  const changeStatus = (targetStatus: string) => (reason: string) =>
    adminClient.patch(`/accounts/${encodeURIComponent(accountId)}/status`, { targetStatus, reason });

  return (
    <>
      <PageTitle
        actions={
          canProcess && account ? (
            <div className="flex flex-wrap gap-[8px]">
              {blocked && !waiting ? (
                <AdminButton variant="primary" onClick={() => setAction("release")}>
                  해제 요청
                </AdminButton>
              ) : null}
              {account.status === "ACTIVE" || account.status === "SUSPENDED" ? (
                <AdminButton onClick={() => setAction("dormant")}>휴면 전환</AdminButton>
              ) : null}
              {account.status === "ACTIVE" ? (
                <AdminButton variant="danger" onClick={() => setAction("suspend")}>
                  계좌 정지
                </AdminButton>
              ) : null}
            </div>
          ) : null
        }
      >
        계좌 {account?.accountNumber ?? accountId}
      </PageTitle>
      <QueryView query={query}>
        {account ? (
          <Card title="계좌 정보">
            <Details
              rows={[
                [
                  "상태",
                  <StatusBadge key="status" value={account.status}>
                    {label(ACCOUNT_STATUS, account.status)}
                  </StatusBadge>,
                ],
                [
                  "소유자",
                  <TextLink key="owner" href={`/admin/customers/${account.customerId}`}>
                    {account.customerName} ({account.customerId})
                  </TextLink>,
                ],
                ["개설일", kst(account.openedAt)],
                ["잔액", won(account.balance)],
                ["묶인 금액", won(account.holdAmount)],
                ["출금 가능 금액", won(account.availableBalance)],
                ...(account.closedAt ? [["해지일", kst(account.closedAt)] as [string, string]] : []),
              ]}
            />
          </Card>
        ) : null}
      </QueryView>
      {release ? (
        <Card title="가장 최근의 해제 요청" actions={releaseActions.buttons(release)}>
          <Details
            rows={[
              [
                "처리 상태",
                <StatusBadge key="status" value={release.status}>
                  {label(RELEASE_STATUS, release.status)}
                </StatusBadge>,
              ],
              ["요청", `${release.requestedByLoginId} · ${kst(release.requestedAt)}`],
              ["요청 사유", release.reason],
              [
                "처리",
                release.decidedAt
                  ? `${release.decidedByLoginId ?? "시스템"} · ${kst(release.decidedAt)}`
                  : null,
              ],
              ["처리 사유", release.decisionReason],
            ]}
          />
        </Card>
      ) : null}
      <Card title="거래내역">
        <QueryView query={transactions}>
          {transactions.data ? (
            <DataTable
              caption="거래내역"
              rows={transactions.rows}
              rowKey={(row) => row.transactionId!}
              empty="거래가 없어요."
              columns={[
                { title: "거래번호", cell: (row) => row.transactionId },
                { title: "시각", cell: (row) => kst(row.createdAt) },
                {
                  title: "종류",
                  cell: (row) =>
                    `${label(TRANSACTION_TYPE, row.type)} · ${row.direction === "OUT" ? "나감" : "들어옴"}`,
                },
                {
                  title: "상태",
                  cell: (row) => (
                    <StatusBadge value={row.status === "PENDING_OTP" ? "PENDING" : row.status}>
                      {label(TRANSACTION_STATUS, row.status)}
                    </StatusBadge>
                  ),
                },
                { title: "금액", number: true, cell: (row) => won(row.amount) },
                { title: "거래 뒤 잔액", number: true, cell: (row) => won(row.balanceAfter) },
                {
                  title: "상대",
                  cell: (row) =>
                    row.counterpartyAccountId ? (
                      <>
                        {row.counterpartyName}{" "}
                        <TextLink href={`/admin/accounts/${row.counterpartyAccountId}`}>
                          {row.counterpartyAccountNumber}
                        </TextLink>
                      </>
                    ) : (
                      "-"
                    ),
                },
                { title: "메모", cell: (row) => row.memo ?? "-" },
              ]}
            />
          ) : null}
        </QueryView>
      </Card>

      {releaseActions.dialog}
      {action === "suspend" ? (
        <ConfirmDialog
          title="이 계좌를 정지할까요?"
          reasonLabel="정지 사유"
          confirmLabel="정지하기"
          danger
          send={changeStatus("SUSPENDED")}
          onClose={() => setAction(null)}
        >
          <ul className="list-disc space-y-[6px] pl-[20px] text-base text-ink">
            <li>새 입금·출금·이체가 바로 막혀요.</li>
            <li>인증을 기다리는 이체는 완료되지 않고 취소돼요.</li>
            <li>이미 접수된 입금은 그대로 반영돼요.</li>
            <li>다시 풀려면 다른 운영자의 승인이 필요해요.</li>
          </ul>
        </ConfirmDialog>
      ) : null}
      {action === "dormant" ? (
        <ConfirmDialog
          title="휴면 계좌로 바꿀까요?"
          reasonLabel="전환 사유"
          confirmLabel="휴면으로 바꾸기"
          send={changeStatus("DORMANT")}
          onClose={() => setAction(null)}
        >
          <p className="break-keep text-base text-ink">
            새 입금·출금·이체와 인증을 기다리는 이체가 막혀요. 대기 중인 해제 요청은 닫히고, 다시 풀려면 다른
            운영자의 승인이 필요해요.
          </p>
        </ConfirmDialog>
      ) : null}
      {action === "release" ? (
        <ConfirmDialog
          title="해제를 요청할까요?"
          reasonLabel="해제 사유"
          confirmLabel="요청하기"
          send={(reason) => adminClient.post(`${path}/release-requests`, { reason })}
          onClose={() => setAction(null)}
        >
          <p className="break-keep text-base text-ink">
            다른 운영자가 승인하면 정상 계좌가 돼요. 본인은 승인할 수 없어요.
          </p>
        </ConfirmDialog>
      ) : null}
    </>
  );
}
