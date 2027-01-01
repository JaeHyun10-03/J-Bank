"use client";

import Link from "next/link";
import { useQuery } from "@tanstack/react-query";
import { PageTitle, QueryView } from "@/components/admin/parts";
import { getData } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Summary = components["schemas"]["AdminSummary"];

function Count({ name, value, href }: { name: string; value: number | undefined; href?: string }) {
  const body = (
    <>
      <span className="text-base text-sub">{name}</span>
      <span className="text-3xl font-bold tabular-nums text-ink">
        {(value ?? 0).toLocaleString("ko-KR")}건
      </span>
    </>
  );
  const style = "flex flex-col gap-[8px] rounded-control bg-white p-[20px]";
  return href ? (
    <Link href={href} className={`${style} hover:outline hover:outline-2 hover:outline-point`}>
      {body}
    </Link>
  ) : (
    <div className={style}>{body}</div>
  );
}

export default function AdminSummaryPage() {
  const query = useQuery({
    queryKey: ["summary"],
    queryFn: () => getData<Summary>("/admin/summary"),
  });
  return (
    <>
      <PageTitle description="지금 처리를 기다리는 일이에요.">요약</PageTitle>
      <QueryView query={query}>
        {query.data ? (
          <div className="grid grid-cols-1 gap-[12px] sm:grid-cols-3">
            <Count
              name="미확인 이상거래"
              value={query.data.openSuspiciousTransactions}
              href="/admin/suspicious?status=OPEN"
            />
            <Count
              name="해제 승인 대기"
              value={query.data.pendingReleaseRequests}
              href="/admin/releases?status=PENDING"
            />
            <Count name="정지된 계좌" value={query.data.suspendedAccounts} />
          </div>
        ) : null}
      </QueryView>
    </>
  );
}
