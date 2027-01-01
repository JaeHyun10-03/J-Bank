import axios, { AxiosError } from "axios";
import { getApiError } from "@/lib/api-error";
import { readCookie } from "@/lib/cookie";
import { mayBeOffline, useServerStatus } from "@/lib/server-status";
import { loginPath } from "./next-path";

/**
 * 운영자 API 전용. 고객용 apiClient를 쓰면 401일 때 고객 토큰을 재발급하고 고객 로그인으로 보내며,
 * 고객의 위조 방지 토큰을 붙인다. 운영자에게는 재발급이 없어 만료되면 바로 로그인 화면으로 간다.
 */
export const adminClient = axios.create({
  baseURL: "/api/proxy/api/v1",
  withCredentials: true,
});

/** 화면이 떠 있으면 새로고침 없이 이동한다. 없으면 주소를 바꾼다. */
let navigate = (path: string) => window.location.assign(path);

export function bindAdminNavigation(next: (path: string) => void) {
  const previous = navigate;
  navigate = next;
  return () => {
    navigate = previous;
  };
}

adminClient.interceptors.request.use((config) => {
  const method = config.method?.toLowerCase();
  if (method && method !== "get") {
    const token = readCookie("OPERATOR-XSRF-TOKEN");
    if (token) config.headers.set("X-CSRF-TOKEN", token);
  }
  return config;
});

adminClient.interceptors.response.use(undefined, (error: AxiosError) => {
  const status = error.response?.status;
  if (mayBeOffline(status)) void useServerStatus.getState().check();

  const { pathname, search } = window.location;
  // 로그인 화면에서 난 401은 비밀번호가 틀린 것이고, 그 화면으로 다시 보낼 이유도 없다.
  if (status === 401 && pathname !== "/admin/login") {
    navigate(loginPath(pathname + search));
  } else if (
    getApiError(error)?.code === "AUTH_007_PASSWORD_CHANGE_REQUIRED" &&
    pathname !== "/admin/password"
  ) {
    navigate("/admin/password");
  }
  return Promise.reject(error);
});
