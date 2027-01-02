"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { LockedNotice } from "@/components/locked-notice";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { PinDots, PinKeypad } from "@/components/pin-keypad";
import { ErrorText, ScreenTitle } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { readLastLoginId } from "@/lib/last-login-id";
import type { components } from "@/types/api";

type ApiResponseLoginResponse = components["schemas"]["ApiResponseLoginResponse"];

/** 이 기기에서 로그인한 적이 있으면 간편비밀번호만 묻는다. 없으면 아이디 로그인으로 보낸다. */
export default function LoginPage() {
  const router = useRouter();
  const login = useAuthStore((s) => s.login);
  // undefined는 아직 읽기 전, null은 저장된 ID가 없음.
  const [loginId, setLoginId] = useState<string | null | undefined>(undefined);
  const [pin, setPin] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [error, setError] = useState<string | null>(null);
  const [locked, setLocked] = useState(false);

  useEffect(() => {
    setLoginId(readLastLoginId());
  }, []);

  useEffect(() => {
    if (loginId === null) router.replace("/login/id");
  }, [loginId, router]);

  useEffect(() => {
    if (pin.length === 6) submit(pin);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [pin]);

  async function submit(password: string) {
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setError(null);
    try {
      const response = await apiClient.post<ApiResponseLoginResponse>("/auth/login", {
        loginId,
        password,
      });
      const data = response.data.data;
      login(data?.customerId ?? "", data?.name ?? "");
      router.push("/");
    } catch (err) {
      const apiError = getApiError(err);
      if (apiError?.code === "AUTH_002_ACCOUNT_LOCKED") {
        setLocked(true);
      } else if (apiError?.code === "AUTH_001_INVALID_CREDENTIALS") {
        setError("비밀번호가 일치하지 않습니다.");
      } else {
        // 서버 장애를 비밀번호 오류로 보이면 사용자가 계속 바꿔 넣다가 계정이 잠긴다.
        setError(resolveDomainError(apiError).message);
      }
      setPin("");
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  if (!loginId) return null;
  if (locked) return <LockedNotice onBack={() => setLocked(false)} />;

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.push("/welcome")} />
      <ScreenTitle
        className="text-center"
        description={submitting ? "로그인하고 있어요..." : "숫자 6자리를 입력해주세요"}
      >
        간편비밀번호
      </ScreenTitle>
      <PinDots value={pin} />
      <ErrorText className="px-[24px] pt-[24px] text-center">{error}</ErrorText>
      <div className="sticky bottom-0 mt-auto w-full bg-white pt-[24px]">
        <div className="flex w-full justify-center pb-[12px]">
          <Link
            href="/login/id"
            className="flex min-h-[44px] items-center rounded-control px-[12px] text-base font-medium text-sub"
          >
            다른 방법으로 로그인
          </Link>
        </div>
        <PinKeypad
          onDigit={(d) => !submitting && setPin((cur) => (cur.length < 6 ? cur + d : cur))}
          onBackspace={() => !submitting && setPin((cur) => cur.slice(0, -1))}
        />
      </div>
    </MobileScreen>
  );
}
