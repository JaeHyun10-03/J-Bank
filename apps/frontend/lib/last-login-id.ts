const KEY = "jbank_last_login_id";

/** 이 기기에서 마지막으로 로그인한 ID. 있으면 로그인 화면이 간편비밀번호만 묻는다. */
export function readLastLoginId(): string | null {
  return window.localStorage.getItem(KEY);
}

export function saveLastLoginId(loginId: string) {
  window.localStorage.setItem(KEY, loginId);
}
