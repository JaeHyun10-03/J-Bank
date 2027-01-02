import { Suspense } from "react";
import { AdminShell } from "@/components/admin/admin-shell";

// 목록 화면이 주소의 조건을 읽어(useSearchParams) Suspense 안에 있어야 빌드된다.
export default function ConsoleLayout({ children }: { children: React.ReactNode }) {
  return (
    <AdminShell>
      <Suspense>{children}</Suspense>
    </AdminShell>
  );
}
