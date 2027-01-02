import { AdminEntry } from "@/components/admin-entry";
import { cn } from "@/lib/utils";

/** 모든 고객 화면의 바깥 틀. 넓은 화면에서는 가운데 430px만 쓴다. */
export function MobileScreen({
  className,
  children,
}: {
  className?: string;
  children: React.ReactNode;
}) {
  return (
    <div className="min-h-screen w-full bg-page">
      <div className={cn("mx-auto flex min-h-screen w-full max-w-[430px] flex-col bg-white", className)}>
        {children}
      </div>
      <AdminEntry />
    </div>
  );
}
