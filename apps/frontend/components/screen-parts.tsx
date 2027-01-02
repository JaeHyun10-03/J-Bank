import { cn } from "@/lib/utils";

/** 화면 제목. 화면마다 하나만 둔다. */
export function ScreenTitle({
  children,
  description,
  className,
}: {
  children: React.ReactNode;
  description?: React.ReactNode;
  className?: string;
}) {
  return (
    <div className={cn("w-full px-[24px] pb-[24px] pt-[12px]", className)}>
      <h1 className="break-keep text-2xl font-bold text-ink [overflow-wrap:anywhere]">{children}</h1>
      {description ? (
        <p className="mt-[8px] break-keep text-base text-sub">{description}</p>
      ) : null}
    </div>
  );
}

/**
 * 화면 맨 아래의 주요 버튼 자리. 내용이 길어도 화면 아래에 붙어 있어 스크롤하지 않고 누를 수 있다.
 * MobileScreen 바로 아래에 둔다.
 */
export function BottomActions({ children }: { children: React.ReactNode }) {
  return (
    <div className="sticky bottom-0 z-10 mt-auto flex w-full flex-col gap-[8px] bg-white px-[24px] pb-[24px] pt-[12px]">
      {children}
    </div>
  );
}

/** 요청이 거절되거나 실패한 이유. */
export function ErrorText({ children, className }: { children: React.ReactNode; className?: string }) {
  if (!children) return null;
  return (
    <p role="alert" className={cn("w-full break-keep text-sm text-danger", className)}>
      {children}
    </p>
  );
}

/** 불러오는 중·비어 있음 같은 상태 안내. */
export function StateText({ children }: { children: React.ReactNode }) {
  return <p className="w-full py-[24px] text-center text-base text-sub">{children}</p>;
}

/** 확인 화면에서 보내기 전에 다시 보여주는 값의 목록. */
export function InfoRows({ rows }: { rows: { label: string; value: React.ReactNode }[] }) {
  return (
    <dl className="flex w-full flex-col gap-[14px] rounded-control bg-panel px-[20px] py-[18px]">
      {rows.map((row) => (
        <div key={row.label} className="flex flex-wrap items-baseline justify-between gap-x-[16px] gap-y-[2px]">
          <dt className="text-base text-sub">{row.label}</dt>
          <dd className="text-right text-base font-medium text-ink [overflow-wrap:anywhere]">{row.value}</dd>
        </div>
      ))}
    </dl>
  );
}
