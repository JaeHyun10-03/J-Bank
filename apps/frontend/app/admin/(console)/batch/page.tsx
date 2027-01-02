"use client";

import { useQuery } from "@tanstack/react-query";
import {
  Card,
  COMPACT,
  DataTable,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { SelectField } from "@/components/text-field";
import { kst, won } from "@/lib/admin/format";
import { BATCH_JOB, BATCH_STATUS, label } from "@/lib/admin/labels";
import { getData, useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import type { components } from "@/types/api";

type Schemas = components["schemas"];
type Job = Schemas["AdminBatchJob"];
type Execution = Schemas["AdminBatchExecution"];
type Reconciliation = Schemas["AdminReconciliation"];

export default function AdminBatchPage() {
  return (
    <>
      <PageTitle description="매일 도는 작업이 끝났는지, 장부가 맞는지 확인해요.">배치 현황</PageTitle>
      <Jobs />
      <Reconciliations />
      <Executions />
    </>
  );
}

function Status({ execution }: { execution: Execution }) {
  return (
    <StatusBadge value={execution.status}>{label(BATCH_STATUS, execution.status)}</StatusBadge>
  );
}

function Jobs() {
  const query = useQuery({
    queryKey: ["batch-jobs"],
    queryFn: () => getData<Job[]>("/admin/batch/jobs"),
  });
  return (
    <Card title="작업별 마지막 실행">
      <QueryView query={query}>
        {query.data ? (
          <DataTable
            caption="작업별 마지막 실행"
            rows={query.data}
            rowKey={(row) => row.job!}
            empty="작업이 없어요."
            columns={[
              { title: "작업", cell: (row) => label(BATCH_JOB, row.job) },
              {
                title: "마지막 결과",
                cell: (row) =>
                  row.lastExecution ? <Status execution={row.lastExecution} /> : "실행한 적 없음",
              },
              { title: "기준일", cell: (row) => row.lastExecution?.runDate ?? "-" },
              { title: "시작", cell: (row) => kst(row.lastExecution?.startedAt) },
              { title: "마지막 성공", cell: (row) => kst(row.lastSucceededAt) },
              { title: "성공한 기준일", cell: (row) => row.lastSuccessRunDate ?? "-" },
            ]}
          />
        ) : null}
      </QueryView>
    </Card>
  );
}

function Reconciliations() {
  const list = useCursorList<Reconciliation>(["reconciliations"], (cursor) =>
    getData<Schemas["CursorPageAdminReconciliation"]>("/admin/reconciliations", {
      cursor,
      size: 10,
    }),
  );
  return (
    <Card title="원장 대사 결과">
      <QueryView query={list}>
        {list.data ? (
          <DataTable
            caption="원장 대사 결과"
            rows={list.rows}
            rowKey={(row) => row.reconciliationId!}
            empty="아직 대사한 기록이 없어요."
            columns={[
              {
                title: "끝난 시각",
                cell: (row) => (
                  <TextLink href={`/admin/batch/reconciliations/${row.reconciliationId}`}>
                    {kst(row.finishedAt)}
                  </TextLink>
                ),
              },
              {
                title: "결과",
                cell: (row) => (
                  <StatusBadge value={row.problem ? "PROBLEM" : "OK"}>
                    {row.problem ? "확인 필요" : "정상"}
                  </StatusBadge>
                ),
              },
              { title: "확인한 계좌", number: true, cell: (row) => count(row.checkedAccounts) },
              { title: "어긋난 계좌", number: true, cell: (row) => count(row.mismatchedAccounts) },
              { title: "이체 출금 합", number: true, cell: (row) => won(row.transferDebitTotal) },
              { title: "이체 입금 합", number: true, cell: (row) => won(row.transferCreditTotal) },
            ]}
          />
        ) : null}
      </QueryView>
    </Card>
  );
}

function Executions() {
  const filters = useFilters();
  const job = filters.get("job") ?? "";
  const list = useCursorList<Execution>(["batch-executions", job], (cursor) =>
    getData<Schemas["CursorPageAdminBatchExecution"]>("/admin/batch/executions", {
      job: job || undefined,
      cursor,
    }),
  );
  return (
    <Card title="실행 이력">
      <div className="max-w-[240px]">
        <SelectField
          label="작업"
          className={COMPACT}
          value={job}
          onChange={(e) => filters.set({ job: e.target.value })}
        >
          <option value="">전체</option>
          {Object.entries(BATCH_JOB).map(([value, name]) => (
            <option key={value} value={value}>
              {name}
            </option>
          ))}
        </SelectField>
      </div>
      <QueryView query={list}>
        {list.data ? (
          <DataTable
            caption="실행 이력"
            rows={list.rows}
            rowKey={(row) => row.executionId!}
            empty="실행한 기록이 없어요."
            columns={[
              { title: "시작", cell: (row) => kst(row.startedAt) },
              { title: "작업", cell: (row) => label(BATCH_JOB, row.job) },
              { title: "결과", cell: (row) => <Status execution={row} /> },
              { title: "기준일", cell: (row) => row.runDate ?? "-" },
              { title: "끝", cell: (row) => kst(row.endedAt) },
              { title: "오류 종류", cell: (row) => row.errorType ?? "-" },
            ]}
          />
        ) : null}
      </QueryView>
    </Card>
  );
}

function count(value: number | undefined) {
  return `${(value ?? 0).toLocaleString("ko-KR")}개`;
}
