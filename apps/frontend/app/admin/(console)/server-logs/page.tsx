"use client";

import { useState } from "react";
import {
  AdminButton,
  Card,
  COMPACT,
  PageTitle,
  QueryView,
  StatusBadge,
} from "@/components/admin/parts";
import { SelectField, TextField } from "@/components/text-field";
import { adminClient } from "@/lib/admin/client";
import { adminErrorMessage } from "@/lib/admin/errors";
import { fromKstInput, kstMillis } from "@/lib/admin/format";
import { label, LOG_LEVEL, LOG_SOURCE } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { useCursorList } from "@/lib/admin/queries";
import { useFilters } from "@/lib/admin/use-filters";
import { getApiError } from "@/lib/api-error";
import type { components } from "@/types/api";

type Line = components["schemas"]["ServerLogLine"];
type Page = components["schemas"]["CursorPageServerLogLine"];

const FIELDS = ["source", "minimumLevel", "requestId", "from", "to"] as const;
type Filter = Record<(typeof FIELDS)[number] | "keyword", string>;

const EMPTY: Filter = {
  source: "",
  minimumLevel: "",
  requestId: "",
  from: "",
  to: "",
  keyword: "",
};
const DAY_MS = 24 * 60 * 60 * 1000;

const ERRORS: Record<string, string> = {
  COMMON_010_TOO_MANY_REQUESTS: "다른 로그 검색이 진행 중이에요. 잠시 뒤 다시 시도해주세요.",
  COMMON_011_SERVICE_UNAVAILABLE: "로그를 불러올 수 없어요. 로그 수집이 꺼져 있을 수 있어요.",
};

function searchError(error: unknown) {
  return ERRORS[getApiError(error)?.code ?? ""] ?? adminErrorMessage(error);
}

function periodError({ from, to }: Filter): string | null {
  if (!from) return null;
  const length = (to ? Date.parse(fromKstInput(to)!) : Date.now()) - Date.parse(fromKstInput(from)!);
  if (length <= 0) return "시작이 끝보다 늦어요.";
  return length > DAY_MS ? "기간은 24시간까지 볼 수 있어요." : null;
}

export default function AdminServerLogsPage() {
  const { isDemo } = useOperator();
  return (
    <>
      <PageTitle description="서버, 배치, DB가 남긴 로그예요. 고객의 값은 가려서 보여주고, 조회한 사실은 감사로그에 남아요.">
        서버 로그
      </PageTitle>
      {isDemo ? (
        <Card>
          <p className="text-base text-ink">체험 계정으로는 서버 로그를 볼 수 없어요.</p>
        </Card>
      ) : (
        <ServerLogs />
      )}
    </>
  );
}

function ServerLogs() {
  const filters = useFilters();
  const [search, setSearch] = useState(() => {
    const filter = { ...EMPTY };
    for (const name of FIELDS) filter[name] = filters.get(name) ?? "";
    // 같은 조건으로 다시 눌러도 그사이 쌓인 로그를 새로 찾게 번호를 붙인다.
    return { filter, turn: 0 };
  });
  const [draft, setDraft] = useState(search.filter);
  const [error, setError] = useState<string | null>(() => periodError(search.filter));
  const applied = search.filter;

  const list = useCursorList<Line>(
    ["server-logs", search],
    async (cursor) => {
      const response = await adminClient.post<{ data: Page }>("/admin/server-logs/search", {
        source: applied.source || undefined,
        minimumLevel: applied.minimumLevel || undefined,
        requestId: applied.requestId || undefined,
        keyword: applied.keyword || undefined,
        from: fromKstInput(applied.from),
        to: fromKstInput(applied.to),
        cursor,
      });
      return response.data.data;
    },
    { enabled: !periodError(applied), retry: false },
  );

  function submit(next: Filter) {
    const trimmed = { ...next, requestId: next.requestId.trim() };
    const problem = periodError(trimmed);
    setDraft(trimmed);
    setError(problem);
    if (problem) return;
    setSearch((now) => ({ filter: trimmed, turn: now.turn + 1 }));
    // 검색어에는 고객의 값이 들어갈 수 있어 주소에 남기지 않는다.
    filters.set(Object.fromEntries(FIELDS.map((name) => [name, trimmed[name]])));
  }

  const change = (values: Partial<Filter>) => setDraft((now) => ({ ...now, ...values }));
  const databaseIncluded = !draft.source || draft.source === "DATABASE";

  return (
    <>
      <Card>
        <form
          noValidate
          className="grid grid-cols-1 items-start gap-[12px] sm:grid-cols-2 lg:grid-cols-3"
          onSubmit={(e) => {
            e.preventDefault();
            submit(draft);
          }}
        >
          <TextField
            label="시작"
            type="datetime-local"
            step={1}
            className={COMPACT}
            value={draft.from}
            error={error}
            hint="비우면 끝에서 1시간 전. 최대 24시간"
            onChange={(e) => change({ from: e.target.value })}
          />
          <TextField
            label="끝"
            type="datetime-local"
            step={1}
            className={COMPACT}
            value={draft.to}
            hint="비우면 지금"
            onChange={(e) => change({ to: e.target.value })}
          />
          <SelectField
            label="종류"
            className={COMPACT}
            value={draft.source}
            onChange={(e) => change({ source: e.target.value })}
          >
            <option value="">전체</option>
            {Object.entries(LOG_SOURCE).map(([value, name]) => (
              <option key={value} value={value}>
                {name}
              </option>
            ))}
          </SelectField>
          <SelectField
            label="등급"
            className={COMPACT}
            value={draft.minimumLevel}
            hint={
              draft.minimumLevel && databaseIncluded
                ? "DB 오류의 상세(DETAIL) 줄은 빠져요"
                : undefined
            }
            onChange={(e) => change({ minimumLevel: e.target.value })}
          >
            <option value="">전체</option>
            <option value="ERROR">오류</option>
            <option value="WARN">경고 이상</option>
          </SelectField>
          <TextField
            label="요청 번호"
            className={COMPACT}
            autoComplete="off"
            maxLength={100}
            value={draft.requestId}
            hint="DB 로그에는 요청 번호가 없어요"
            onChange={(e) => change({ requestId: e.target.value })}
          />
          <TextField
            label="검색어"
            className={COMPACT}
            autoComplete="off"
            maxLength={100}
            value={draft.keyword}
            hint="적은 글자 그대로 찾아요"
            onChange={(e) => change({ keyword: e.target.value })}
          />
          <div className="flex flex-wrap gap-[8px] sm:col-span-2 lg:col-span-3">
            <AdminButton type="submit" variant="primary">
              검색
            </AdminButton>
            <AdminButton onClick={() => submit(EMPTY)}>조건 지우기</AdminButton>
          </div>
        </form>
      </Card>
      {periodError(applied) ? null : (
        <Card>
          <QueryView query={list} errorMessage={searchError}>
            {list.data ? <Lines lines={list.rows} /> : null}
          </QueryView>
        </Card>
      )}
    </>
  );
}

function Lines({ lines }: { lines: Line[] }) {
  if (lines.length === 0) {
    return (
      <p className="break-keep py-[24px] text-center text-base text-sub">
        조건에 맞는 로그가 없어요. 로그는 15일 동안만 보관해요.
      </p>
    );
  }
  return (
    <ol aria-label="로그" className="flex flex-col">
      {lines.map((line, index) => (
        // 뒤에 붙기만 하는 목록이고 로그에는 번호가 없다.
        <li key={index} className="flex flex-col gap-[6px] border-b border-line py-[12px] last:border-0">
          <div className="flex flex-wrap items-center gap-x-[10px] gap-y-[4px] text-sm text-sub">
            <time dateTime={line.at} className="tabular-nums">
              {kstMillis(line.at)}
            </time>
            <span>{label(LOG_SOURCE, line.source)}</span>
            {line.level ? (
              <StatusBadge value={line.level}>{label(LOG_LEVEL, line.level)}</StatusBadge>
            ) : null}
            {line.requestId ? (
              <span className="[overflow-wrap:anywhere]">요청 {line.requestId}</span>
            ) : null}
          </div>
          <pre className="whitespace-pre-wrap font-mono text-sm text-ink [overflow-wrap:anywhere]">
            {line.message}
          </pre>
          {line.errorType ? (
            <p className="text-sm text-danger [overflow-wrap:anywhere]">{line.errorType}</p>
          ) : null}
          {line.stackTrace ? (
            <details>
              <summary className="min-h-[44px] cursor-pointer content-center text-sm font-semibold text-brand">
                스택 보기
              </summary>
              <pre className="whitespace-pre-wrap rounded-control bg-page p-[12px] font-mono text-sm text-ink [overflow-wrap:anywhere]">
                {line.stackTrace}
              </pre>
            </details>
          ) : null}
          {line.truncated ? <p className="text-sm text-sub">길어서 뒤를 잘랐어요.</p> : null}
        </li>
      ))}
    </ol>
  );
}
