"use client";

import { useParams } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import {
  Card,
  DataTable,
  Details,
  PageTitle,
  QueryView,
  TextLink,
} from "@/components/admin/parts";
import { kst, won } from "@/lib/admin/format";
import { getData } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Detail = components["schemas"]["AdminReconciliationDetail"];

export default function AdminReconciliationPage() {
  const { reconciliationId } = useParams<{ reconciliationId: string }>();
  const query = useQuery({
    queryKey: ["reconciliation", reconciliationId],
    queryFn: () =>
      getData<Detail>(`/admin/reconciliations/${encodeURIComponent(reconciliationId)}`),
  });
  const result = query.data?.result;
  const mismatches = query.data?.mismatches ?? [];
  const hidden = (result?.mismatchedAccounts ?? 0) - mismatches.length;

  return (
    <>
      <PageTitle description="계좌의 잔액과 거래 원장을 비교한 결과예요. 잔액을 고치지는 않아요.">
        원장 대사 {reconciliationId}
      </PageTitle>
      <QueryView query={query}>
        {result ? (
          <>
            <Card title={result.problem ? "확인이 필요해요" : "장부가 맞아요"}>
              <Details
                rows={[
                  ["끝난 시각", kst(result.finishedAt)],
                  ["확인한 계좌", `${result.checkedAccounts}개`],
                  ["어긋난 계좌", `${result.mismatchedAccounts}개`],
                  ["이체 출금 합", won(result.transferDebitTotal)],
                  ["이체 입금 합", won(result.transferCreditTotal)],
                  ["아직 반영하지 않은 입금", won(result.unappliedCreditTotal)],
                  ["이체 출금과 입금", result.transferBalanced ? "일치" : "불일치"],
                  ["1분 넘게 반영하지 않은 입금", `${result.staleCreditCount}건`],
                ]}
              />
            </Card>
            <Card title="어긋난 계좌">
              <DataTable
                caption="어긋난 계좌"
                rows={mismatches}
                rowKey={(row) => row.accountId!}
                empty="어긋난 계좌가 없어요."
                columns={[
                  {
                    title: "계좌",
                    cell: (row) => (
                      <TextLink href={`/admin/accounts/${row.accountId}`}>{row.accountId}</TextLink>
                    ),
                  },
                  { title: "계좌의 잔액", number: true, cell: (row) => won(row.cachedBalance) },
                  { title: "원장의 합", number: true, cell: (row) => won(row.ledgerBalance) },
                  {
                    title: "차이",
                    number: true,
                    cell: (row) => won(Number(row.cachedBalance) - Number(row.ledgerBalance)),
                  },
                ]}
              />
              {hidden > 0 ? (
                <p className="text-base text-sub">
                  계좌 번호 순으로 {mismatches.length}개만 보여요. {hidden}개가 더 있어요.
                </p>
              ) : null}
            </Card>
          </>
        ) : null}
      </QueryView>
    </>
  );
}
