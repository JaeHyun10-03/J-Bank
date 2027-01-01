"use client";

import { useState } from "react";
import {
  AdminButton,
  Card,
  DataTable,
  PageTitle,
  QueryView,
  TextLink,
} from "@/components/admin/parts";
import { PeriodFields } from "@/components/admin/period-fields";
import { daysBetween, kst, won } from "@/lib/admin/format";
import { CTR_STATUS, label } from "@/lib/admin/labels";
import { getData, useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import type { components } from "@/types/api";

type Report = components["schemas"]["AdminCtrReport"];
type Page = components["schemas"]["CursorPageAdminCtrReport"];

function isReversed(from: string, to: string) {
  const days = daysBetween(from, to);
  return days !== null && days < 1;
}

export default function AdminCtrReportsPage() {
  const filters = useFilters();
  const from = filters.get("from") ?? "";
  const to = filters.get("to") ?? "";
  const [draft, setDraft] = useState({ from, to });
  const invalid = isReversed(from, to);
  const list = useCursorList<Report>(
    ["ctr-reports", from, to],
    (cursor) =>
      getData<Page>("/admin/ctr-reports", {
        from: from || undefined,
        to: to || undefined,
        cursor,
      }),
    { enabled: !invalid },
  );

  return (
    <>
      <PageTitle description="하루 현금 입출금이 1천만 원 이상인 계좌예요. 실제 보고 기관에는 보내지 않는 목업이에요.">
        고액현금거래
      </PageTitle>
      <Card>
        <form
          noValidate
          className="grid grid-cols-1 items-start gap-[12px] sm:grid-cols-2 lg:grid-cols-4"
          onSubmit={(e) => {
            e.preventDefault();
            if (!isReversed(draft.from, draft.to)) filters.set(draft);
          }}
        >
          <PeriodFields
            from={draft.from}
            to={draft.to}
            error={isReversed(draft.from, draft.to) ? "시작일이 끝일보다 늦어요." : null}
            hint="거래일 기준. 비우면 전체"
            onChange={(period) => setDraft((now) => ({ ...now, ...period }))}
          />
          <div className="flex flex-wrap gap-[8px] sm:col-span-2 lg:col-span-4">
            <AdminButton type="submit" variant="primary">
              조회
            </AdminButton>
            <AdminButton
              onClick={() => {
                setDraft({ from: "", to: "" });
                filters.set({ from: undefined, to: undefined });
              }}
            >
              전체 기간
            </AdminButton>
          </div>
        </form>
      </Card>
      {invalid ? null : (
        <Card>
          <QueryView query={list}>
            {list.data ? (
              <DataTable
                caption="고액현금거래 보고대상"
                rows={list.rows}
                rowKey={(row) => row.reportId!}
                empty="기간 안에 보고대상이 없어요."
                columns={[
                  { title: "거래일", cell: (row) => row.transactionDate },
                  {
                    title: "고객",
                    cell: (row) => (
                      <TextLink href={`/admin/customers/${row.customerId}`}>
                        {row.customerName}
                      </TextLink>
                    ),
                  },
                  {
                    title: "계좌",
                    cell: (row) => (
                      <TextLink href={`/admin/accounts/${row.accountId}`}>
                        {row.accountNumber}
                      </TextLink>
                    ),
                  },
                  { title: "현금 합계", number: true, cell: (row) => won(row.totalCashAmount) },
                  { title: "상태", cell: (row) => label(CTR_STATUS, row.status) },
                  { title: "찾은 시각", cell: (row) => kst(row.createdAt) },
                ]}
              />
            ) : null}
          </QueryView>
        </Card>
      )}
    </>
  );
}
