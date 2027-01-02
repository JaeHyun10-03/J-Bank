"use client";

import { Card, DataTable, PageTitle, QueryView, TextLink } from "@/components/admin/parts";
import { ClosingStatus, closingName } from "@/components/admin/closing";
import { kst } from "@/lib/admin/format";
import { getData, useCursorList } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Schemas = components["schemas"];

export default function AdminAccountingPage() {
  const list = useCursorList<Schemas["AdminDailyClosing"]>(["daily-closings"], (cursor) =>
    getData<Schemas["CursorPageAdminDailyClosing"]>("/admin/daily-closings", { cursor }),
  );
  return (
    <>
      <PageTitle description="하루의 모든 거래에서 차변과 대변이 맞는지 확인하고 계정별 잔액을 확정한 기록이에요.">
        일마감
      </PageTitle>
      <Card>
        <QueryView query={list}>
          {list.data ? (
            <DataTable
              caption="일마감"
              rows={list.rows}
              rowKey={(row) => row.closingId!}
              empty="아직 마감한 기록이 없어요."
              columns={[
                {
                  title: "날짜",
                  cell: (row) => (
                    <TextLink href={`/admin/accounting/${row.closingId}`}>{closingName(row)}</TextLink>
                  ),
                },
                { title: "결과", cell: (row) => <ClosingStatus closing={row} /> },
                { title: "어긋난 거래", number: true, cell: (row) => count(row.mismatchCount) },
                { title: "늦게 들어온 기록", number: true, cell: (row) => count(row.lateEntryCount) },
                { title: "처리한 시각", cell: (row) => kst(row.finishedAt) },
              ]}
            />
          ) : null}
        </QueryView>
      </Card>
    </>
  );
}

function count(value: number | undefined) {
  return `${(value ?? 0).toLocaleString("ko-KR")}건`;
}
