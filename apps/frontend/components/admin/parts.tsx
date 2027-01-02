"use client";

import Link from "next/link";
import { useId, useRef } from "react";
import { ErrorText } from "@/components/screen-parts";
import { adminErrorMessage } from "@/lib/admin/errors";
import { useDialogFocus } from "@/lib/use-dialog-focus";
import { cn } from "@/lib/utils";

const BUTTON = {
  primary: "bg-brand text-white",
  secondary: "border border-line bg-white text-ink",
  danger: "bg-danger text-white",
} as const;

/** 고객 화면보다 정보가 빽빽해 버튼도 낮다. 누르는 자리는 44px를 지킨다. */
export function AdminButton({
  variant = "secondary",
  className,
  type = "button",
  ...props
}: { variant?: keyof typeof BUTTON } & React.ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      type={type}
      className={cn(
        "min-h-[44px] shrink-0 whitespace-nowrap rounded-control px-[16px] text-base font-semibold transition-colors disabled:bg-line disabled:text-off",
        BUTTON[variant],
        className,
      )}
      {...props}
    />
  );
}

export function PageTitle({
  children,
  description,
  actions,
}: {
  children: React.ReactNode;
  description?: React.ReactNode;
  actions?: React.ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-[12px]">
      <div className="min-w-0">
        <h1 className="break-keep text-2xl font-bold text-ink">{children}</h1>
        {description ? <p className="mt-[4px] break-keep text-base text-sub">{description}</p> : null}
      </div>
      {actions}
    </div>
  );
}

export function Card({
  title,
  actions,
  children,
}: {
  title?: string;
  actions?: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <section className="flex min-w-0 flex-col gap-[16px] rounded-control bg-white p-[20px]">
      {title ? (
        <div className="flex flex-wrap items-center justify-between gap-[8px]">
          <h2 className="text-lg font-bold text-ink">{title}</h2>
          {actions}
        </div>
      ) : null}
      {children}
    </section>
  );
}

const TONE: Record<string, string> = {
  SUSPENDED: "bg-red-50 text-danger",
  CONFIRMED: "bg-red-50 text-danger",
  DISABLED: "bg-red-50 text-danger",
  FAILED: "bg-red-50 text-danger",
  ABANDONED: "bg-red-50 text-danger",
  PROBLEM: "bg-red-50 text-danger",
  BLOCKED: "bg-red-50 text-danger",
  LATE: "bg-amber-50 text-amber-900",
  ERROR: "bg-red-50 text-danger",
  WARN: "bg-amber-50 text-amber-900",
  STALLED: "bg-amber-50 text-amber-900",
  NOT_CHECKED: "bg-amber-50 text-amber-900",
  RUNNING: "bg-point-soft text-brand",
  OPEN: "bg-amber-50 text-amber-900",
  PENDING: "bg-amber-50 text-amber-900",
  INVESTIGATING: "bg-point-soft text-brand",
};

/** 상태 표시. 색만으로 구분하지 않게 항상 글자를 함께 쓴다. */
export function StatusBadge({ value, children }: { value?: string | null; children: React.ReactNode }) {
  return (
    <span
      className={cn(
        "inline-block whitespace-nowrap rounded-full px-[10px] py-[2px] text-sm font-semibold",
        TONE[value ?? ""] ?? "bg-page text-ink",
      )}
    >
      {children}
    </span>
  );
}

/** 이름과 값의 목록. 값이 없으면 "-"로 보인다. */
export function Details({ rows }: { rows: [string, React.ReactNode][] }) {
  return (
    <dl className="grid grid-cols-1 gap-x-[24px] gap-y-[14px] sm:grid-cols-2 xl:grid-cols-3">
      {rows.map(([name, value]) => (
        <div key={name} className="min-w-0">
          <dt className="text-sm text-sub">{name}</dt>
          <dd className="mt-[2px] text-base font-medium text-ink [overflow-wrap:anywhere]">
            {value === null || value === undefined || value === "" ? "-" : value}
          </dd>
        </div>
      ))}
    </dl>
  );
}

export function TextLink({ href, children }: { href: string; children: React.ReactNode }) {
  return (
    <Link href={href} className="font-semibold text-brand underline underline-offset-4">
      {children}
    </Link>
  );
}

type Column<T> = { title: string; cell: (row: T) => React.ReactNode; number?: boolean };

/**
 * 넓은 화면에서는 표, 좁은 화면에서는 한 건씩 쌓은 카드로 보인다. 좁은 화면에서 display를 바꾸면 브라우저가
 * 표로 읽어 주지 않게 되므로 역할을 직접 적는다.
 */
export function DataTable<T>({
  caption,
  columns,
  rows,
  rowKey,
  empty,
}: {
  caption: string;
  columns: Column<T>[];
  rows: T[];
  rowKey: (row: T) => string;
  empty: string;
}) {
  if (rows.length === 0) return <p className="py-[24px] text-center text-base text-sub">{empty}</p>;
  return (
    <table role="table" className="block w-full text-left text-base text-ink lg:table">
      <caption className="sr-only">{caption}</caption>
      <thead role="rowgroup" className="sr-only lg:not-sr-only lg:table-header-group">
        <tr role="row">
          {columns.map((column) => (
            <th
              key={column.title}
              role="columnheader"
              scope="col"
              className={cn(
                "whitespace-nowrap border-b border-line px-[10px] py-[8px] text-sm font-medium text-sub",
                column.number && "text-right",
              )}
            >
              {column.title}
            </th>
          ))}
        </tr>
      </thead>
      <tbody role="rowgroup" className="block lg:table-row-group">
        {rows.map((row) => (
          <tr
            key={rowKey(row)}
            role="row"
            className="block border-b border-line py-[10px] last:border-0 lg:table-row lg:py-0"
          >
            {columns.map((column) => (
              <td
                key={column.title}
                role="cell"
                className={cn(
                  "flex min-w-0 items-baseline justify-between gap-[16px] py-[4px] lg:table-cell lg:px-[10px] lg:py-[10px]",
                  column.number && "tabular-nums lg:whitespace-nowrap lg:text-right",
                )}
              >
                <span aria-hidden className="shrink-0 text-sm text-sub lg:hidden">
                  {column.title}
                </span>
                <span
                  className={cn(
                    "min-w-0 text-right [overflow-wrap:anywhere]",
                    // 표에서는 한 칸에 여러 줄이 들어가도 제목과 같은 쪽에 맞춘다.
                    !column.number && "lg:block lg:text-left",
                  )}
                >
                  {column.cell(row)}
                </span>
              </td>
            ))}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

type ListState = {
  isPending: boolean;
  isError: boolean;
  error: unknown;
  refetch: () => unknown;
  hasNextPage?: boolean;
  isFetchingNextPage?: boolean;
  fetchNextPage?: () => unknown;
};

/** 불러오는 중·실패·더 보기를 목록마다 같은 모양으로 보인다. */
export function QueryView({
  query,
  errorMessage = adminErrorMessage,
  children,
}: {
  query: ListState;
  errorMessage?: (error: unknown) => string;
  children: React.ReactNode;
}) {
  if (query.isPending) {
    return (
      <p role="status" className="py-[24px] text-center text-base text-sub">
        불러오는 중이에요
      </p>
    );
  }
  const retry = (
    <div className="flex flex-col items-start gap-[12px]">
      <ErrorText>{query.isError ? errorMessage(query.error) : null}</ErrorText>
      {query.isError ? <AdminButton onClick={() => query.refetch()}>다시 불러오기</AdminButton> : null}
    </div>
  );
  return (
    <>
      {query.isError ? retry : null}
      {children}
      {query.hasNextPage ? (
        <AdminButton
          className="self-center"
          disabled={query.isFetchingNextPage}
          onClick={() => query.fetchNextPage?.()}
        >
          더 보기
        </AdminButton>
      ) : null}
    </>
  );
}

/** 확인이 필요한 일을 하는 가운데 창. 보내는 동안에는 결과를 놓치지 않게 닫히지 않는다. */
export function Dialog({
  title,
  onClose,
  busy = false,
  children,
}: {
  title: string;
  onClose: () => void;
  busy?: boolean;
  children: React.ReactNode;
}) {
  const panelRef = useRef<HTMLDivElement>(null);
  const titleId = useId();
  const close = () => {
    if (!busy) onClose();
  };
  const handleKeyDown = useDialogFocus(panelRef, close);
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center p-[16px]">
      <div className="absolute inset-0 bg-black/40" onClick={close} />
      <div
        ref={panelRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        onKeyDown={handleKeyDown}
        className="relative flex max-h-full w-full max-w-[520px] flex-col gap-[20px] overflow-y-auto rounded-control bg-white p-[24px] outline-none"
      >
        <h2 id={titleId} className="text-xl font-bold text-ink">
          {title}
        </h2>
        {children}
      </div>
    </div>
  );
}

export function DialogActions({ children }: { children: React.ReactNode }) {
  return <div className="flex flex-wrap justify-end gap-[8px]">{children}</div>;
}

/** 어드민의 입력칸 높이. */
export const COMPACT = "min-h-[44px] text-base";
