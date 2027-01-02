"use client";

import { useState } from "react";
import {
  AdminButton,
  Card,
  COMPACT,
  DataTable,
  PageTitle,
  QueryView,
  TextLink,
} from "@/components/admin/parts";
import { PeriodFields } from "@/components/admin/period-fields";
import { SelectField, TextField } from "@/components/text-field";
import { daysBetween, endOfDay, kst, kstDate, startOfDay, toKstInput, won } from "@/lib/admin/format";
import { ACTOR, AUDIT_EVENT, AUDIT_TARGET, auditDetail, label } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { getData, useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import type { components } from "@/types/api";

type Log = components["schemas"]["AuditLogResponse"];
type Page = components["schemas"]["CursorPageAuditLogResponse"];

const MAX_DAYS = 92;
const LOG_RANGE_MS = 5 * 60 * 1000;
const FIELDS = ["eventType", "actorType", "actorId", "targetType", "targetId", "requestId"] as const;
type Field = (typeof FIELDS)[number];
type Filter = Record<Field | "from" | "to", string>;

const TARGET_LIST: Record<string, string> = {
  CUSTOMER_SEARCH: "고객 검색",
  SUSPICIOUS_TRANSACTIONS: "이상거래",
  RELEASE_REQUESTS: "해제 요청",
  CTR_REPORTS: "고액현금거래",
  SERVER_LOG: "서버 로그",
};

function periodError(from: string, to: string): string | null {
  const days = daysBetween(from, to);
  if (days === null) return "시작일과 끝일을 모두 골라주세요.";
  if (days < 1) return "시작일이 끝일보다 늦어요.";
  return days > MAX_DAYS ? `기간은 ${MAX_DAYS}일까지 볼 수 있어요.` : null;
}

export default function AdminAuditLogsPage() {
  const { isDemo } = useOperator();
  const filters = useFilters();
  // 기간을 비워 두면 서버가 요청할 때마다 "지금부터 7일"을 새로 세어, 이어 받는 동안 범위가 움직인다.
  // 처음 연 날짜로 고정해 보낸다.
  const [today] = useState(() => kstDate());
  const [weekAgo] = useState(() => kstDate(6));
  const applied = {
    ...Object.fromEntries(FIELDS.map((name) => [name, filters.get(name) ?? ""])),
    from: filters.get("from") ?? weekAgo,
    to: filters.get("to") ?? today,
  } as Filter;
  const [draft, setDraft] = useState(applied);
  const [error, setError] = useState<string | null>(null);
  const invalid = periodError(applied.from, applied.to);

  const list = useCursorList<Log>(
    ["audit-logs", applied],
    (cursor) =>
      getData<Page>("/admin/audit-logs", {
        ...Object.fromEntries(FIELDS.map((name) => [name, applied[name] || undefined])),
        from: startOfDay(applied.from),
        to: endOfDay(applied.to),
        cursor,
      }),
    { enabled: !invalid },
  );

  const change = (values: Partial<Filter>) => setDraft((now) => ({ ...now, ...values }));
  const text = (name: Field, title: string, hint?: string) => (
    <TextField
      label={title}
      hint={hint}
      className={COMPACT}
      autoComplete="off"
      maxLength={100}
      value={draft[name]}
      onChange={(e) => change({ [name]: e.target.value })}
    />
  );
  const select = (name: Field, title: string, options: Record<string, string>) => (
    <SelectField
      label={title}
      className={COMPACT}
      value={draft[name]}
      onChange={(e) => change({ [name]: e.target.value })}
    >
      <option value="">전체</option>
      {Object.entries(options).map(([value, name]) => (
        <option key={value} value={value}>
          {name}
        </option>
      ))}
    </SelectField>
  );

  return (
    <>
      <PageTitle description="누가 언제 무엇을 했는지 남긴 기록이에요.">감사로그</PageTitle>
      <Card>
        <form
          noValidate
          className="grid grid-cols-1 items-start gap-[12px] sm:grid-cols-2 lg:grid-cols-4"
          onSubmit={(e) => {
            e.preventDefault();
            const problem = periodError(draft.from, draft.to);
            setError(problem);
            if (problem) return;
            const next = { ...draft };
            for (const name of FIELDS) next[name] = next[name].trim();
            setDraft(next);
            filters.set(next);
          }}
        >
          <PeriodFields
            from={draft.from}
            to={draft.to}
            error={error ?? invalid}
            hint={`최대 ${MAX_DAYS}일`}
            onChange={change}
          />
          {select("eventType", "한 일", AUDIT_EVENT)}
          {select("actorType", "한 사람의 종류", ACTOR)}
          {isDemo ? null : (
            <>
              {text("actorId", "한 사람의 번호")}
              {select("targetType", "대상의 종류", AUDIT_TARGET)}
              {text("targetId", "대상의 번호")}
              {text("requestId", "요청 번호", "응답의 X-Request-Id")}
            </>
          )}
          <div className="flex flex-wrap gap-[8px] sm:col-span-2 lg:col-span-4">
            <AdminButton type="submit" variant="primary">
              조회
            </AdminButton>
            <AdminButton
              onClick={() => {
                const empty = Object.fromEntries(FIELDS.map((name) => [name, ""]));
                setError(null);
                setDraft({ ...empty, from: weekAgo, to: today } as Filter);
                filters.set({ ...empty, from: undefined, to: undefined });
              }}
            >
              조건 지우기
            </AdminButton>
          </div>
        </form>
      </Card>
      {invalid ? null : (
        <Card>
          <QueryView query={list}>
            {list.data ? (
              <DataTable
                caption="감사로그"
                rows={list.rows}
                rowKey={(row) => String(row.logId)}
                empty="조건에 맞는 기록이 없어요."
                columns={[
                  { title: "시각", cell: (row) => kst(row.occurredAt) },
                  { title: "한 일", cell: (row) => label(AUDIT_EVENT, row.eventType) },
                  {
                    title: "한 사람",
                    cell: (row) => `${label(ACTOR, row.actorType)} ${row.actorId ?? ""}`.trim(),
                  },
                  {
                    title: "대상",
                    cell: (row) =>
                      `${label(AUDIT_TARGET, row.targetType)} ${label(TARGET_LIST, row.targetId)}`,
                  },
                  // 체험에는 상세와 요청 번호를 주지 않는다. 빈칸을 늘어놓는 대신 칸을 없앤다.
                  ...(isDemo
                    ? []
                    : [
                        { title: "상세", cell: (row: Log) => <LogDetail log={row} /> },
                        {
                          title: "요청 번호",
                          cell: (row: Log) =>
                            row.requestId ? (
                              <span className="text-sm">
                                <TextLink href={serverLogPath(row)}>{row.requestId}</TextLink>
                              </span>
                            ) : (
                              "-"
                            ),
                        },
                      ]),
                ]}
              />
            ) : null}
          </QueryView>
        </Card>
      )}
    </>
  );
}

/** 그 요청이 남긴 서버 로그. 기록 시각과 로그 시각은 조금 다를 수 있어 앞뒤 5분을 본다. */
function serverLogPath(log: Log) {
  const at = Date.parse(log.occurredAt!);
  const params = new URLSearchParams({
    requestId: log.requestId!,
    from: toKstInput(at - LOG_RANGE_MS),
    to: toKstInput(at + LOG_RANGE_MS),
  });
  return `/admin/server-logs?${params}`;
}

/** 사건마다 담는 값이 다르다. 이름을 모르는 값도 그대로 보인다. */
function LogDetail({ log }: { log: Log }) {
  const entries = Object.entries(log.detail ?? {});
  if (entries.length === 0) return <>-</>;
  return (
    <ul className="text-sm">
      {entries.map(([name, raw]) => {
        const [title, value] = auditDetail(log.eventType, name, raw);
        return (
          <li key={name} className="[overflow-wrap:anywhere]">
            <span className="text-sub">{title}</span> {name === "amount" ? won(value) : value}
          </li>
        );
      })}
    </ul>
  );
}
