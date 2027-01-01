const HOME = "/admin";

/**
 * 로그인한 뒤 돌아갈 주소. 주소창의 값은 남이 만든 링크일 수 있어 어드민 안의 주소만 쓴다.
 * 글자만 비교하면 `/admin/../`나 `/admin/\evil`이 통과하므로 브라우저와 같은 방식으로 해석한 결과를 본다.
 */
export function safeNextPath(next: string | null | undefined): string {
  if (!next?.startsWith("/admin/")) return HOME;
  const base = "http://internal.invalid";
  let url: URL;
  try {
    url = new URL(next, base);
  } catch {
    return HOME;
  }
  const inside = url.origin === base && url.pathname.startsWith("/admin/");
  // 로그인 화면으로 돌아가면 제자리를 맴돈다.
  if (!inside || url.pathname === "/admin/login") return HOME;
  return url.pathname + url.search;
}

export function loginPath(current: string): string {
  return current.startsWith("/admin/") && !current.startsWith("/admin/login")
    ? `/admin/login?next=${encodeURIComponent(current)}`
    : "/admin/login";
}
