import type { Metadata } from "next";

// 최상위 layout은 검색을 허용한다. 어드민만 막는다.
export const metadata: Metadata = {
  title: "어드민",
  robots: { index: false, follow: false },
};

export default function AdminLayout({ children }: { children: React.ReactNode }) {
  return children;
}
