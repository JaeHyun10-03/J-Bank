"use client";

import {
  AdminButton,
  Card,
  COMPACT,
  DataTable,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { useCaseActions } from "@/components/admin/case-actions";
import { PeriodFields } from "@/components/admin/period-fields";
import { SelectField } from "@/components/text-field";
import { daysBetween, endOfDay, kst, startOfDay, won } from "@/lib/admin/format";
import { CASE_STATUS, FDS_RULE, label } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { getData, useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import type { components } from "@/types/api";

type Row = components["schemas"]["AdminSuspiciousTransaction"];
type Page = components["schemas"]["CursorPageAdminSuspiciousTransaction"];

export default function AdminSuspiciousPage() {
  const { canProcess } = useOperator();
  const filters = useFilters();
  const cases = useCaseActions();
  const status = filters.get("status");
  const ruleType = filters.get("ruleType");
  const from = filters.get("from");
  const to = filters.get("to");
  const reversed = (daysBetween(from, to) ?? 1) < 1;

  const list = useCursorList<Row>(
    ["suspicious", status, ruleType, from, to],
    (cursor) =>
      getData<Page>("/admin/suspicious-transactions", {
        status,
        ruleType,
        from: startOfDay(from),
        to: endOfDay(to),
        cursor,
      }),
    { enabled: !reversed },
  );

  return (
    <>
      <PageTitle description="규칙에 걸린 거래예요. 맡은 사람과 관리자가 결론을 내요.">이상거래</PageTitle>
      <Card>
        <div className="grid grid-cols-1 items-start gap-[12px] sm:grid-cols-2 lg:grid-cols-4">
          <SelectField
            label="처리 상태"
            className={COMPACT}
            value={status ?? ""}
            onChange={(e) => filters.set({ status: e.target.value })}
          >
            <option value="">전체</option>
            {Object.entries(CASE_STATUS).map(([value, name]) => (
              <option key={value} value={value}>
                {name}
              </option>
            ))}
          </SelectField>
          <SelectField
            label="규칙"
            className={COMPACT}
            value={ruleType ?? ""}
            onChange={(e) => filters.set({ ruleType: e.target.value })}
          >
            <option value="">전체</option>
            {Object.entries(FDS_RULE).map(([value, name]) => (
              <option key={value} value={value}>
                {name}
              </option>
            ))}
          </SelectField>
          <PeriodFields
            from={from ?? ""}
            to={to ?? ""}
            hint="비우면 전체 기간이에요."
            error={reversed ? "시작일이 끝일보다 늦어요." : null}
            onChange={filters.set}
          />
        </div>
        {status || ruleType || from || to ? (
          <AdminButton
            className="self-start"
            onClick={() =>
              filters.set({ status: undefined, ruleType: undefined, from: undefined, to: undefined })
            }
          >
            조건 지우기
          </AdminButton>
        ) : null}
        {reversed ? null : (
          <QueryView query={list}>
            {list.data ? (
              <DataTable
                caption="이상거래 목록"
                rows={list.rows}
                rowKey={(row) => row.suspiciousTransactionId!}
                empty="조건에 맞는 이상거래가 없어요."
                columns={[
                  { title: "탐지 시각", cell: (row) => kst(row.detectedAt) },
                  {
                    title: "규칙",
                    cell: (row) => (
                      <>
                        {label(FDS_RULE, row.ruleType)}
                        <span className="block text-sm text-sub">{row.detail}</span>
                      </>
                    ),
                  },
                  { title: "거래번호", cell: (row) => row.transactionId },
                  {
                    title: "계좌",
                    cell: (row) => (
                      <TextLink href={`/admin/accounts/${row.accountId}`}>{row.accountNumber}</TextLink>
                    ),
                  },
                  { title: "금액", number: true, cell: (row) => won(row.amount) },
                  {
                    title: "처리 상태",
                    cell: (row) => (
                      <>
                        <StatusBadge value={row.status}>{label(CASE_STATUS, row.status)}</StatusBadge>
                        {row.memo ? (
                          <span className="mt-[2px] block text-sm text-sub">{row.memo}</span>
                        ) : null}
                      </>
                    ),
                  },
                  { title: "담당자", cell: (row) => row.assignedToLoginId ?? "-" },
                  ...(canProcess
                    ? [{ title: "할 일", cell: (row: Row) => cases.buttons(row) ?? "-" }]
                    : []),
                ]}
              />
            ) : null}
          </QueryView>
        )}
      </Card>
      {cases.dialog}
    </>
  );
}
