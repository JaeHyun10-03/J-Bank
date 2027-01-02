"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { OPERATOR_KEY } from "@/components/admin/admin-shell";
import { AppButton } from "@/components/app-button";
import { ErrorText } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { getApiError } from "@/lib/api-error";
import { adminClient } from "@/lib/admin/client";
import { adminErrorMessage, isUnknownOutcome } from "@/lib/admin/errors";
import { safeNextPath } from "@/lib/admin/next-path";

export default function AdminLoginPage() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const [loginId, setLoginId] = useState("");
  const [password, setPassword] = useState("");
  const [pending, setPending] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const sending = useRef(false);

  async function signIn(path: string, body?: object) {
    if (sending.current) return;
    sending.current = true;
    setPending(true);
    setError(null);
    try {
      await adminClient.post(path, body);
      // 앞 사람의 정보가 잠깐이라도 보이지 않게 지우고 들어간다.
      queryClient.removeQueries({ queryKey: OPERATOR_KEY });
      router.replace(safeNextPath(new URLSearchParams(window.location.search).get("next")));
    } catch (e) {
      const disabled = path.endsWith("demo-login") && getApiError(e)?.code === "COMMON_004_NOT_FOUND";
      if (disabled) setError("지금은 체험을 열어 두지 않았어요.");
      else setError(isUnknownOutcome(e) ? "서버에 연결하지 못했어요. 잠시 후 다시 시도해주세요." : adminErrorMessage(e));
      setPassword("");
      setPending(false);
      sending.current = false;
    }
  }

  return (
    <main className="flex min-h-dvh items-center justify-center bg-page p-[16px]">
      <div className="flex w-full max-w-[420px] flex-col gap-[20px] rounded-control bg-white p-[28px]">
        <div>
          <h1 className="text-2xl font-bold text-ink">J-Bank 어드민</h1>
          <p className="mt-[4px] text-base text-sub">운영자 계정으로 로그인해주세요.</p>
        </div>
        <form
          noValidate
          className="flex flex-col gap-[16px]"
          onSubmit={(e) => {
            e.preventDefault();
            void signIn("/admin/auth/login", { loginId: loginId.trim(), password });
          }}
        >
          <TextField
            label="운영자 아이디"
            autoComplete="username"
            maxLength={50}
            value={loginId}
            onChange={(e) => setLoginId(e.target.value)}
          />
          <TextField
            label="비밀번호"
            type="password"
            autoComplete="current-password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
          />
          <ErrorText>{error}</ErrorText>
          <AppButton type="submit" disabled={pending || !loginId.trim() || !password}>
            로그인
          </AppButton>
        </form>
        <div className="flex flex-col gap-[8px] border-t border-line pt-[20px]">
          <AppButton
            variant="secondary"
            disabled={pending}
            onClick={() => void signIn("/admin/auth/demo-login")}
          >
            체험으로 둘러보기
          </AppButton>
          <p className="break-keep text-sm text-sub">
            로그인 없이 30분 동안 조회만 할 수 있어요. 개인정보는 가려져 있어요.
          </p>
        </div>
      </div>
    </main>
  );
}
