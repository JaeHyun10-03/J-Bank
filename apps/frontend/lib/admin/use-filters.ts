import { usePathname, useRouter, useSearchParams } from "next/navigation";

/**
 * 목록의 조건을 주소에 둔다. 새로고침하거나 다시 로그인해도 보던 조건이 남는다. 상태·기간·내부 번호만 넣고,
 * 고객 이름 같은 검색어는 접속 기록에 남지 않게 여기에 두지 않는다.
 */
export function useFilters() {
  const router = useRouter();
  const pathname = usePathname();
  const params = useSearchParams();

  return {
    get: (name: string) => params.get(name) || undefined,
    set: (values: Record<string, string | undefined>) => {
      const next = new URLSearchParams(params.toString());
      for (const [name, value] of Object.entries(values)) {
        if (value) next.set(name, value);
        else next.delete(name);
      }
      const query = next.toString();
      router.replace(query ? `${pathname}?${query}` : pathname, { scroll: false });
    },
  };
}
