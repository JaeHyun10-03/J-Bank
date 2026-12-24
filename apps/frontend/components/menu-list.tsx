import Link from "next/link";
import { ChevronRight, type LucideIcon } from "lucide-react";

const ROW =
  "flex min-h-[56px] w-full items-center gap-[14px] rounded-control py-[8px] text-left text-base font-medium text-ink";

function RowContent({ Icon, label }: { Icon: LucideIcon; label: string }) {
  return (
    <>
      <span className="flex size-[36px] shrink-0 items-center justify-center rounded-full bg-point-soft">
        <Icon className="size-[18px] text-brand" strokeWidth={1.8} aria-hidden />
      </span>
      <span className="flex-1">{label}</span>
      <ChevronRight className="size-[18px] shrink-0 text-off" strokeWidth={2} aria-hidden />
    </>
  );
}

/** 누르면 화면이 바뀌는 메뉴 한 줄. */
export function MenuLink({ href, Icon, label }: { href: string; Icon: LucideIcon; label: string }) {
  return (
    <Link href={href} className={ROW}>
      <RowContent Icon={Icon} label={label} />
    </Link>
  );
}

/** 누르면 바로 동작하는 메뉴 한 줄. */
export function MenuButton({
  onClick,
  Icon,
  label,
}: {
  onClick: () => void;
  Icon: LucideIcon;
  label: string;
}) {
  return (
    <button type="button" onClick={onClick} className={ROW}>
      <RowContent Icon={Icon} label={label} />
    </button>
  );
}

/** 제목이 있는 메뉴 묶음. */
export function MenuSection({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section className="w-full rounded-card bg-white px-[20px] py-[16px]">
      <h2 className="pb-[4px] text-base font-bold text-ink">{title}</h2>
      {children}
    </section>
  );
}
