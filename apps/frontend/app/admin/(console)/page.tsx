"use client";

import Link from "next/link";
import { useQuery } from "@tanstack/react-query";
import { PageTitle, QueryView, TextLink } from "@/components/admin/parts";
import { label } from "@/lib/admin/labels";
import { getData } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Summary = components["schemas"]["AdminSummary"];

function Count({ value, ...props }: { name: string; value: number | undefined; href?: string }) {
  return <Tile {...props} value={`${(value ?? 0).toLocaleString("ko-KR")}건`} />;
}

function Tile({ name, value, href }: { name: string; value: string; href?: string }) {
  const body = (
    <>
      <span className="text-base text-sub">{name}</span>
      <span className="text-3xl font-bold tabular-nums text-ink">
        {value}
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

const RECONCILIATION: Record<string, string> = {
  NO_RECORD: "기록 없음",
  OK: "정상",
  PROBLEM: "확인 필요",
};

const CLOSING: Record<string, string> = { OK: "정상", BEHIND: "밀림", BLOCKED: "막힘" };

/** 처리할 일의 건수와 달리 그냥 두면 안 되는 일. 없으면 자리도 차지하지 않는다. */
function Warnings({ summary }: { summary: Summary }) {
  const warnings = [
    summary.failedBatchJobs ? `배치 작업 ${summary.failedBatchJobs}개가 실패했어요.` : null,
    summary.reconciliation === "PROBLEM" ? "원장 대사에서 맞지 않는 값이 나왔어요." : null,
    summary.dailyClosing === "BLOCKED" ? "맞지 않는 거래가 있어 일마감이 막혔어요." : null,
    summary.dailyClosing === "BEHIND" ? "어제까지 중 마감하지 않은 날이 있어요." : null,
  ].filter(Boolean);
  const closing = summary.dailyClosing && summary.dailyClosing !== "OK";
  if (warnings.length === 0) return null;
  return (
    <div role="alert" className="flex flex-col gap-[8px] rounded-control bg-red-50 p-[20px]">
      {warnings.map((warning) => (
        <p key={warning} className="break-keep text-base font-semibold text-danger">
          {warning}
        </p>
      ))}
      <p className="flex flex-wrap gap-x-[16px] gap-y-[8px]">
        <TextLink href="/admin/batch">배치 현황에서 확인하기</TextLink>
        {closing ? <TextLink href="/admin/accounting">일마감에서 확인하기</TextLink> : null}
      </p>
    </div>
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
          <>
            <Warnings summary={query.data} />
            <div className="grid grid-cols-1 gap-[12px] sm:grid-cols-2 lg:grid-cols-4">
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
              <Tile
                name="마지막 원장 대사"
                value={label(RECONCILIATION, query.data.reconciliation)}
                href="/admin/batch"
              />
              <Tile
                name="일마감"
                value={label(CLOSING, query.data.dailyClosing)}
                href="/admin/accounting"
              />
            </div>
          </>
        ) : null}
      </QueryView>
    </>
  );
}
