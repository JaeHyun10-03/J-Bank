import { NextRequest, NextResponse } from "next/server";
import { loginPath } from "@/lib/admin/next-path";

/**
 * 화면플로우차트 3절의 "인증 쿠키 있음?" 분기를 라우팅 단계에서 처리한다. access_token은
 * JWT TTL과 같은 maxAge로 발급되므로, 만료되면 브라우저가 쿠키 자체를 지운다 — 존재 여부만
 * 봐도 "있음/없음"은 구분되고 "만료"는 자연스럽게 "없음"과 같은 신호가 된다. access_token만
 * 없고 refresh_token은 남아 있으면 그대로 통과시킨다 — apiClient의 401 인터셉터가 첫 API
 * 호출에서 조용히 재발급을 시도한다(이중으로 처리할 필요 없음). 둘 다 없을 때만 로그인으로
 * 보낸다.
 */
const PUBLIC_PATHS = [
  "/welcome",
  "/login",
  "/login/id",
  "/signup",
  "/signup/name",
  "/signup/ssn",
  "/signup/phone",
  "/signup/otp",
  "/signup/pin",
];

/**
 * 어드민은 고객과 다른 쿠키를 쓴다. 고객으로 로그인했어도 운영자 쿠키가 없으면 어드민 로그인으로 보내고,
 * 운영자 쿠키로는 고객 화면에 들어가지 못한다. 쿠키가 진짜인지는 API가 판정한다.
 */
function adminMiddleware(request: NextRequest) {
  const { pathname, search } = request.nextUrl;
  if (pathname === "/admin/login" || request.cookies.has("operator_token")) {
    return NextResponse.next();
  }
  return NextResponse.redirect(new URL(loginPath(pathname + search), request.url));
}

export function middleware(request: NextRequest) {
  const { pathname } = request.nextUrl;
  if (pathname === "/admin" || pathname.startsWith("/admin/")) {
    return adminMiddleware(request);
  }

  if (PUBLIC_PATHS.includes(request.nextUrl.pathname)) {
    return NextResponse.next();
  }

  const hasAuthCookie =
    request.cookies.has("access_token") || request.cookies.has("refresh_token");
  if (!hasAuthCookie) {
    return NextResponse.redirect(new URL("/welcome", request.url));
  }

  return NextResponse.next();
}

export const config = {
  matcher: ["/((?!api|_next/static|_next/image|favicon.ico).*)"],
};
