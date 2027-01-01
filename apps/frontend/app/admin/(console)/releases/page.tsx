"use client";

import {
  Card,
  COMPACT,
  DataTable,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { useReleaseActions } from "@/components/admin/release-actions";
import { SelectField } from "@/components/text-field";
import { kst } from "@/lib/admin/format";
import { label, RELEASE_STATUS } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { getData, useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import type { components } from "@/types/api";

type Request = components["schemas"]["AdminReleaseRequest"];
type Page = components["schemas"]["CursorPageAdminReleaseRequest"];

export default function AdminReleasesPage() {
  const { canProcess } = useOperator();
  const filters = useFilters();
  const release = useReleaseActions();
  const status = filters.get("status");
  const list = useCursorList<Request>(["releases", status], (cursor) =>
    getData<Page>("/admin/release-requests", { status, cursor }),
  );

  return (
    <>
      <PageTitle description="정지·휴면 계좌는 요청한 사람이 아닌 다른 운영자가 승인해야 정상이 돼요.">
        해제 승인
      </PageTitle>
      <Card>
        <div className="sm:max-w-[240px]">
          <SelectField
            label="처리 상태"
            className={COMPACT}
            value={status ?? ""}
            onChange={(e) => filters.set({ status: e.target.value })}
          >
            <option value="">전체</option>
            {Object.entries(RELEASE_STATUS).map(([value, name]) => (
              <option key={value} value={value}>
                {name}
              </option>
            ))}
          </SelectField>
        </div>
        <QueryView query={list}>
          {list.data ? (
            <DataTable
              caption="해제 요청 목록"
              rows={list.rows}
              rowKey={(row) => row.releaseRequestId!}
              empty="해제 요청이 없어요."
              columns={[
                { title: "요청 시각", cell: (row) => kst(row.requestedAt) },
                {
                  title: "계좌",
                  cell: (row) => (
                    <TextLink href={`/admin/accounts/${row.accountId}`}>{row.accountNumber}</TextLink>
                  ),
                },
                { title: "소유자", cell: (row) => row.customerName },
                { title: "요청한 사람", cell: (row) => row.requestedByLoginId },
                { title: "사유", cell: (row) => row.reason ?? "-" },
                {
                  title: "처리 상태",
                  cell: (row) => (
                    <StatusBadge value={row.status}>{label(RELEASE_STATUS, row.status)}</StatusBadge>
                  ),
                },
                {
                  title: "처리한 사람",
                  cell: (row) => (row.decidedAt ? row.decidedByLoginId ?? "시스템" : "-"),
                },
                ...(canProcess
                  ? [{ title: "할 일", cell: (row: Request) => release.buttons(row) ?? "-" }]
                  : []),
              ]}
            />
          ) : null}
        </QueryView>
      </Card>
      {release.dialog}
    </>
  );
}
