import Link from "next/link";
import { Home, Menu, ReceiptText, ShoppingBag } from "lucide-react";
import { cn } from "@/lib/utils";

const TABS = [
  { label: "홈", href: "/", Icon: Home },
  { label: "상품", href: "/products", Icon: ShoppingBag },
  { label: "내역", href: "/history", Icon: ReceiptText },
  { label: "전체", href: "/menu", Icon: Menu },
] as const;

/** 앱 전역 하단 탭. */
export function BottomTabBar({ active }: { active: (typeof TABS)[number]["label"] }) {
  return (
    <nav
      aria-label="하단 메뉴"
      className="sticky bottom-0 z-10 mt-auto flex w-full border-t border-line bg-white px-[8px] pb-[20px] pt-[8px]"
    >
      {TABS.map(({ label, href, Icon }) => (
        <Link
          key={label}
          href={href}
          aria-current={label === active ? "page" : undefined}
          className={cn(
            "flex min-h-[48px] flex-1 flex-col items-center justify-center gap-[4px] rounded-control text-xs",
            label === active ? "font-semibold text-point" : "text-sub",
          )}
        >
          <Icon className="size-[22px]" strokeWidth={1.8} aria-hidden />
          {label}
        </Link>
      ))}
    </nav>
  );
}
