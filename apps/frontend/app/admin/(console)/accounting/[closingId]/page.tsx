"use client";

import { useParams } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { ClosingStatus, closingName } from "@/components/admin/closing";
import {
  Card,
  DataTable,
  Details,
  PageTitle,
  QueryView,
  TextLink,
} from "@/components/admin/parts";
import { kst, won } from "@/lib/admin/format";
import {
  CLOSING_BLOCK_REASON,
  CLOSING_MISMATCH,
  ENTRY_TYPE,
  GL_ACCOUNT,
  TRANSACTION_TYPE,
  label,
} from "@/lib/admin/labels";
import { getData } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Detail = components["schemas"]["AdminDailyClosingDetail"];
type Balance = NonNullable<Detail["balances"]>[number];

/** 막힌 날은 들어갈 거래가 정해지지 않았고, 기초잔액은 거래마다의 기록이 없다. */
function hasEntries(detail: Detail) {
  return detail.closing?.type === "DAILY" && detail.closing.status === "CLOSED";
}

export default function AdminDailyClosingPage() {
  const { closingId } = useParams<{ closingId: string }>();
  const query = useQuery({
    queryKey: ["daily-closing", closingId],
    queryFn: () => getData<Detail>(`/admin/daily-closings/${encodeURIComponent(closingId)}`),
  });
  const closing = query.data?.closing;
  return (
    <>
      <PageTitle
        description={
          closing?.type === "OPENING"
            ? "회계 기록을 시작한 시각의 계정별 잔액이에요."
            : "하루 동안 계정마다 들어오고 나간 금액이에요."
        }
      >
        {closing ? `일계표 ${closingName(closing)}` : "일계표"}
      </PageTitle>
      <QueryView query={query}>
        {query.data && closing ? (
          <>
            {closing.status === "BLOCKED" ? <Blocked detail={query.data} /> : null}
            <Card title="마감">
              <Details
                rows={[
                  ["결과", <ClosingStatus key="status" closing={closing} />],
                  ["시작", closing.periodStart ? `${kst(closing.periodStart)}부터` : "-"],
                  ["끝", `${kst(closing.periodEnd)} 전까지`],
                  ["처리한 시각", kst(closing.finishedAt)],
                  [
                    "늦게 들어온 기록",
                    closing.status === "BLOCKED" && closing.lateEntryCount
                      ? `${closing.lateEntryCount}건. 목록은 마감된 뒤에 나와요`
                      : `${closing.lateEntryCount}건`,
                  ],
                ]}
              />
            </Card>
            <Balances detail={query.data} />
            <LateEntries detail={query.data} />
          </>
        ) : null}
      </QueryView>
    </>
  );
}

function Blocked({ detail }: { detail: Detail }) {
  const closing = detail.closing!;
  const mismatches = detail.mismatches ?? [];
  const hidden = (closing.mismatchCount ?? 0) - mismatches.length;
  return (
    <>
      <div role="alert" className="flex flex-col gap-[8px] rounded-control bg-red-50 p-[20px]">
        <p className="break-keep text-base font-semibold text-danger">
          {label(CLOSING_BLOCK_REASON, closing.blockedReason)}
        </p>
        <p className="break-keep text-base text-ink">
          이 날과 뒤의 날은 마감되지 않았어요. 원인을 고치면 다음 배치가 이 날부터 다시 마감해요.
        </p>
      </div>
      {closing.blockedReason === "MISMATCHED_ENTRIES" ? (
        <Card title={`어긋난 거래 ${closing.mismatchCount}건`}>
          <DataTable
            caption="어긋난 거래"
            rows={mismatches}
            rowKey={(row) => row.transactionId!}
            empty="어긋난 거래가 없어요."
            columns={[
              { title: "거래번호", cell: (row) => row.transactionId },
              { title: "종류", cell: (row) => label(TRANSACTION_TYPE, row.transactionType) },
              { title: "금액", number: true, cell: (row) => won(row.amount) },
              { title: "어긋난 이유", cell: (row) => label(CLOSING_MISMATCH, row.reason) },
            ]}
          />
          {hidden > 0 ? (
            <p className="text-base text-sub">
              거래번호 순으로 {mismatches.length}건만 보여요. {hidden}건이 더 있어요.
            </p>
          ) : null}
        </Card>
      ) : null}
    </>
  );
}

function Balances({ detail }: { detail: Detail }) {
  const balances = detail.balances ?? [];
  const total = (pick: (row: Balance) => number | undefined) =>
    balances.reduce((sum, row) => sum + Number(pick(row) ?? 0), 0);
  const opening = detail.closing?.type === "OPENING";
  return (
    <Card title="계정별 금액">
      {detail.closing?.status === "BLOCKED" && balances.length > 0 ? (
        <p className="break-keep text-base text-sub">
          확정하지 못한 값이에요. 얼마나 다른지 볼 때만 쓰세요.
        </p>
      ) : null}
      <DataTable
        caption="계정별 금액"
        rows={balances}
        rowKey={(row) => row.account!}
        empty="더한 금액이 없어요."
        columns={[
          {
            title: "계정",
            cell: (row) =>
              hasEntries(detail) ? (
                <TextLink
                  href={`/admin/accounting/${detail.closing!.closingId}/accounts/${row.account}`}
                >
                  {label(GL_ACCOUNT, row.account)}
                </TextLink>
              ) : (
                label(GL_ACCOUNT, row.account)
              ),
          },
          { title: "느는 쪽", cell: (row) => label(ENTRY_TYPE, row.increasesOn) },
          ...(opening
            ? []
            : [
                { title: "앞 잔액", number: true, cell: (row: Balance) => won(row.openingBalance) },
                { title: "차변", number: true, cell: (row: Balance) => won(row.debitTotal) },
                { title: "대변", number: true, cell: (row: Balance) => won(row.creditTotal) },
              ]),
          { title: "잔액", number: true, cell: (row) => won(row.closingBalance) },
        ]}
      />
      {!opening && balances.length > 0 ? (
        <Details
          rows={[
            ["차변 합계", won(total((row) => row.debitTotal))],
            ["대변 합계", won(total((row) => row.creditTotal))],
          ]}
        />
      ) : null}
    </Card>
  );
}

function LateEntries({ detail }: { detail: Detail }) {
  const entries = detail.lateEntries ?? [];
  if (entries.length === 0) return null;
  const hidden = (detail.closing?.lateEntryCount ?? 0) - entries.length;
  return (
    <Card title="늦게 들어온 기록">
      <p className="break-keep text-base text-sub">
        앞 마감이 끝난 뒤에 저장된 기록이에요. 앞 마감을 바꾸지 않고 이 날의 금액에 넣었어요.
      </p>
      <DataTable
        caption="늦게 들어온 기록"
        rows={entries}
        rowKey={(row) => `${row.account}-${row.transactionId}-${row.entryType}`}
        empty=""
        columns={[
          { title: "거래 시각", cell: (row) => kst(row.occurredAt) },
          { title: "거래번호", cell: (row) => row.transactionId },
          { title: "계정", cell: (row) => label(GL_ACCOUNT, row.account) },
          { title: "차·대변", cell: (row) => label(ENTRY_TYPE, row.entryType) },
          { title: "금액", number: true, cell: (row) => won(row.amount) },
        ]}
      />
      {hidden > 0 ? (
        <p className="text-base text-sub">
          최신순으로 {entries.length}건만 보여요. {hidden}건이 더 있어요.
        </p>
      ) : null}
    </Card>
  );
}
