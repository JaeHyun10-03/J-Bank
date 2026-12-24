import Link from "next/link";
import { cn } from "@/lib/utils";

const VARIANTS = {
  primary: "bg-brand text-white",
  secondary: "bg-page text-ink",
  danger: "bg-danger text-white",
} as const;

const BASE =
  "flex min-h-[56px] w-full items-center justify-center break-keep rounded-control px-[12px] py-[8px] text-center text-lg font-semibold transition-colors";

type Common = {
  variant?: keyof typeof VARIANTS;
  className?: string;
  children: React.ReactNode;
};

/** 고객 화면의 버튼은 모두 이것을 쓴다. 모양·크기·색이 화면마다 달라지지 않게 한다. */
export function AppButton({
  variant = "primary",
  className,
  type = "button",
  ...props
}: Common & React.ButtonHTMLAttributes<HTMLButtonElement>) {
  return (
    <button
      type={type}
      className={cn(BASE, VARIANTS[variant], "disabled:bg-line disabled:text-off", className)}
      {...props}
    />
  );
}

/** 버튼 모양의 화면 이동. */
export function AppLinkButton({
  variant = "primary",
  className,
  href,
  children,
}: Common & { href: string }) {
  return (
    <Link href={href} className={cn(BASE, VARIANTS[variant], className)}>
      {children}
    </Link>
  );
}
