"use client";

import { useParams } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { closingName } from "@/components/admin/closing";
import {
  Card,
  DataTable,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { kst, won } from "@/lib/admin/format";
import { ENTRY_TYPE, GL_ACCOUNT, TRANSACTION_TYPE, label } from "@/lib/admin/labels";
import { getData, useCursorList } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Schemas = components["schemas"];

/** 내역이 비어 있는 이유. 거래가 없는 것과 아직 정해지지 않은 것을 구분한다. */
function emptyMessage(closing: Schemas["AdminDailyClosing"] | undefined) {
  if (closing?.type === "OPENING") return "기초잔액은 합계만 있고 거래별 내역이 없어요.";
  if (closing?.status === "BLOCKED") return "마감이 막힌 날이라 들어갈 거래가 아직 정해지지 않았어요.";
  return "이 날 이 계정에는 거래가 없어요.";
}

export default function AdminAccountEntriesPage() {
  const { closingId, account } = useParams<{ closingId: string; account: string }>();
  const path = `/admin/daily-closings/${encodeURIComponent(closingId)}`;
  const detail = useQuery({
    queryKey: ["daily-closing", closingId],
    queryFn: () => getData<Schemas["AdminDailyClosingDetail"]>(path),
  });
  const list = useCursorList<Schemas["AdminAccountingEntry"]>(
    ["accounting-entries", closingId, account],
    (cursor) =>
      getData<Schemas["CursorPageAdminAccountingEntry"]>(
        `${path}/accounts/${encodeURIComponent(account)}/entries`,
        { cursor },
      ),
    // 빈 이유를 알아야 목록을 그릴 수 있다.
    { enabled: detail.isSuccess },
  );
  const closing = detail.data?.closing;
  return (
    <>
      <PageTitle
        description={
          <TextLink href={`/admin/accounting/${closingId}`}>
            {closing ? `일계표 ${closingName(closing)}` : "일계표"}로 돌아가기
          </TextLink>
        }
      >
        {label(GL_ACCOUNT, account)} 내역
      </PageTitle>
      <Card>
        <QueryView query={detail.isSuccess ? list : detail}>
          {list.data ? (
            <DataTable
              caption="계정 내역"
              rows={list.rows}
              rowKey={(row) => row.entryId!}
              empty={emptyMessage(closing)}
              columns={[
                {
                  title: "거래 시각",
                  cell: (row) => (
                    <>
                      {kst(row.occurredAt)}{" "}
                      {row.late ? <StatusBadge value="LATE">늦게 들어옴</StatusBadge> : null}
                    </>
                  ),
                },
                { title: "거래번호", cell: (row) => row.transactionId },
                { title: "종류", cell: (row) => label(TRANSACTION_TYPE, row.transactionType) },
                { title: "차·대변", cell: (row) => label(ENTRY_TYPE, row.entryType) },
                { title: "금액", number: true, cell: (row) => won(row.amount) },
              ]}
            />
          ) : null}
        </QueryView>
      </Card>
    </>
  );
}
