/** @jest-environment node */
import { NextRequest } from "next/server";
import { metadata } from "@/app/admin/layout";
import { loginPath, safeNextPath } from "@/lib/admin/next-path";
import { middleware } from "@/middleware";

/** 주어진 쿠키로 들어갔을 때 보내지는 곳. 그대로 통과하면 null. */
function visit(path: string, ...cookies: string[]) {
  const request = new NextRequest(`http://localhost${path}`, {
    headers: { cookie: cookies.map((name) => `${name}=x`).join("; ") },
  });
  const location = middleware(request).headers.get("location");
  return location ? location.replace("http://localhost", "") : null;
}

describe("어드민 접근", () => {
  it("운영자 쿠키가 없으면 보던 주소를 들고 어드민 로그인으로 간다", () => {
    expect(visit("/admin")).toBe("/admin/login");
    expect(visit("/admin/releases?status=PENDING")).toBe(
      `/admin/login?next=${encodeURIComponent("/admin/releases?status=PENDING")}`,
    );
    expect(visit("/admin/login")).toBeNull();
  });

  it("고객과 운영자의 쿠키는 서로의 화면을 열지 못한다", () => {
    expect(visit("/admin/customers", "access_token", "refresh_token")).toMatch(/^\/admin\/login/);
    expect(visit("/", "operator_token")).toBe("/welcome");
    expect(visit("/admin/customers", "operator_token")).toBeNull();
    expect(visit("/", "access_token")).toBeNull();
    expect(visit("/administrator", "operator_token")).toBe("/welcome");
  });

  it.each([
    ["/admin/accounts/1?x=2", "/admin/accounts/1?x=2"],
    [null, "/admin"],
    ["", "/admin"],
    ["/", "/admin"],
    ["/accounts/1", "/admin"],
    ["https://evil.example/admin/", "/admin"],
    ["//evil.example/admin/", "/admin"],
    ["/admin/../accounts/1", "/admin"],
    ["/admin/%2e%2e/accounts/1", "/admin"],
    ["/admin/..\\..\\\\evil.example", "/admin"],
    ["/admin/\\evil.example", "/admin//evil.example"],
    ["/\\evil.example/admin/", "/admin"],
    ["javascript:alert(1)//admin/", "/admin"],
    ["/admin/login?next=/admin/login", "/admin"],
  ])("돌아갈 주소 %s는 %s로 간다", (next, expected) => {
    expect(safeNextPath(next)).toBe(expected);
  });

  it("로그인 화면 자신은 돌아갈 주소로 남기지 않는다", () => {
    expect(loginPath("/admin/login?next=x")).toBe("/admin/login");
    expect(loginPath("/admin/operators")).toBe("/admin/login?next=%2Fadmin%2Foperators");
  });

  it("검색엔진에 노출하지 않는다", () => {
    expect(metadata.robots).toEqual({ index: false, follow: false });
  });
});
