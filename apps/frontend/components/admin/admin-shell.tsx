"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { AdminButton, QueryView } from "@/components/admin/parts";
import { ErrorText } from "@/components/screen-parts";
import { adminClient, bindAdminNavigation } from "@/lib/admin/client";
import { actionErrorMessage } from "@/lib/admin/errors";
import { ROLE, type Operator, type Role } from "@/lib/admin/labels";
import { OperatorProvider } from "@/lib/admin/operator";
import { getData } from "@/lib/admin/queries";
import { cn } from "@/lib/utils";

const MENU: { href: string; name: string; hiddenFor?: Role[] }[] = [
  { href: "/admin", name: "요약" },
  { href: "/admin/customers", name: "고객·계좌" },
  { href: "/admin/suspicious", name: "이상거래" },
  { href: "/admin/releases", name: "해제 승인" },
  { href: "/admin/ctr-reports", name: "고액현금거래" },
  { href: "/admin/accounting", name: "일마감" },
  { href: "/admin/batch", name: "배치 현황" },
  { href: "/admin/audit-logs", name: "감사로그" },
  { href: "/admin/server-logs", name: "서버 로그", hiddenFor: ["DEMO"] },
  { href: "/admin/operators", name: "운영자", hiddenFor: ["VIEWER", "PROCESSOR", "DEMO"] },
  { href: "/admin/password", name: "내 비밀번호", hiddenFor: ["DEMO"] },
];

/** 계좌 상세는 고객 메뉴에서 들어간다. */
function isCurrent(href: string, pathname: string) {
  if (href === "/admin") return pathname === href;
  return (
    pathname.startsWith(href) ||
    (href === "/admin/customers" && pathname.startsWith("/admin/accounts"))
  );
}

export const OPERATOR_KEY = ["admin-operator"];

/** 로그인한 운영자를 확인한 뒤에만 안쪽 화면을 그린다. 역할을 모르는 채로 버튼을 보이지 않기 위해서다. */
export function AdminShell({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const pathname = usePathname();
  const queryClient = useQueryClient();
  const me = useQuery({
    queryKey: OPERATOR_KEY,
    queryFn: () => getData<Operator>("/admin/me"),
    retry: false,
    // 다른 탭에서 다른 운영자로 들어왔거나 역할이 바뀌었으면 돌아왔을 때 알아챈다.
    refetchOnWindowFocus: "always",
  });

  useEffect(() => bindAdminNavigation((path) => router.replace(path)), [router]);

  const operator = me.data;
  const mustChangePassword = operator?.passwordChangeRequired ?? false;
  const lockedToPassword = mustChangePassword && pathname !== "/admin/password";
  useEffect(() => {
    if (lockedToPassword) router.replace("/admin/password");
  }, [lockedToPassword, router]);

  if (!operator) {
    return (
      <main className="mx-auto max-w-[1200px] p-[24px]">
        <QueryView query={me}>{null}</QueryView>
      </main>
    );
  }

  const menu = mustChangePassword
    ? []
    : MENU.filter((item) => !item.hiddenFor?.includes(operator.role));
  return (
    <div className="min-h-dvh bg-page text-ink">
      <header className="border-b border-line bg-white">
        <div className="mx-auto flex max-w-[1200px] flex-wrap items-center justify-between gap-x-[16px] gap-y-[8px] px-[16px] py-[10px]">
          <p className="text-lg font-bold text-brand">J-Bank 어드민</p>
          <LogoutArea
            operator={operator}
            onLoggedOut={() => {
              queryClient.removeQueries({ queryKey: OPERATOR_KEY });
              router.replace("/admin/login");
            }}
          />
        </div>
        {menu.length > 0 ? (
          <nav aria-label="어드민 메뉴" className="mx-auto max-w-[1200px] px-[8px]">
            <ul className="flex flex-wrap">
              {menu.map((item) => {
                const current = isCurrent(item.href, pathname);
                return (
                  <li key={item.href}>
                    <Link
                      href={item.href}
                      aria-current={current ? "page" : undefined}
                      className={cn(
                        "flex min-h-[44px] items-center border-b-2 px-[12px] text-base font-semibold",
                        current ? "border-brand text-brand" : "border-transparent text-sub",
                      )}
                    >
                      {item.name}
                    </Link>
                  </li>
                );
              })}
            </ul>
          </nav>
        ) : null}
      </header>
      {operator.role === "DEMO" ? (
        <p role="note" className="bg-point-soft px-[16px] py-[10px] text-center text-base text-ink">
          체험 중이에요. 조회만 할 수 있고, 개인정보는 서버에서 가린 값만 보여요.
        </p>
      ) : null}
      <main className="mx-auto flex max-w-[1200px] flex-col gap-[20px] px-[16px] py-[24px]">
        {lockedToPassword ? null : (
          <OperatorProvider
            key={operator.operatorId}
            operator={operator}
            refreshOperator={() => void me.refetch()}
          >
            {children}
          </OperatorProvider>
        )}
      </main>
    </div>
  );
}

function LogoutArea({ operator, onLoggedOut }: { operator: Operator; onLoggedOut: () => void }) {
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function logout() {
    setPending(true);
    setError(null);
    try {
      await adminClient.post("/admin/auth/logout");
      onLoggedOut();
    } catch (e) {
      // 서버가 토큰을 폐기하지 못했으면 로그아웃됐다고 보이지 않는다.
      setError(actionErrorMessage(e));
      setPending(false);
    }
  }

  return (
    <div className="flex min-w-0 flex-wrap items-center gap-[12px]">
      <p className="min-w-0 text-base text-sub [overflow-wrap:anywhere]">
        {operator.loginId} · {ROLE[operator.role]}
      </p>
      <AdminButton disabled={pending} onClick={logout}>
        로그아웃
      </AdminButton>
      <ErrorText className="w-auto">{error}</ErrorText>
    </div>
  );
}
