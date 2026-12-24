"use client";

import { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { zodResolver } from "@hookform/resolvers/zod";
import { useForm } from "react-hook-form";
import { z } from "zod";
import { AppButton } from "@/components/app-button";
import { LockedNotice } from "@/components/locked-notice";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { saveLastLoginId } from "@/lib/last-login-id";
import type { components } from "@/types/api";

const loginSchema = z.object({
  loginId: z.string().min(1, "로그인ID를 입력하세요"),
  password: z.string().min(1, "비밀번호를 입력하세요"),
});

type LoginForm = z.infer<typeof loginSchema>;
type ApiResponseLoginResponse = components["schemas"]["ApiResponseLoginResponse"];

export default function LoginIdPage() {
  const router = useRouter();
  const login = useAuthStore((state) => state.login);
  const [locked, setLocked] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<LoginForm>({ resolver: zodResolver(loginSchema) });

  async function onSubmit(values: LoginForm) {
    setFormError(null);
    try {
      const response = await apiClient.post<ApiResponseLoginResponse>("/auth/login", values);
      const data = response.data.data;
      login(data?.customerId ?? "", data?.name ?? "");
      saveLastLoginId(values.loginId);
      router.push("/");
    } catch (error) {
      const apiError = getApiError(error);
      if (apiError?.code === "AUTH_002_ACCOUNT_LOCKED") {
        setLocked(true);
      } else if (apiError?.code === "AUTH_001_INVALID_CREDENTIALS") {
        setFormError("로그인ID 또는 비밀번호가 일치하지 않습니다.");
      } else {
        setFormError(resolveDomainError(apiError).message);
      }
    }
  }

  if (locked) return <LockedNotice onBack={() => setLocked(false)} />;

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.push("/welcome")} />
      <ScreenTitle>로그인</ScreenTitle>
      <form onSubmit={handleSubmit(onSubmit)} noValidate className="flex w-full flex-1 flex-col">
        <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
          <TextField
            label="로그인ID"
            autoComplete="username"
            error={errors.loginId?.message}
            {...register("loginId")}
          />
          <TextField
            label="비밀번호"
            type="password"
            autoComplete="current-password"
            error={errors.password?.message}
            {...register("password")}
          />
          <ErrorText>{formError}</ErrorText>
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={isSubmitting}>
            로그인
          </AppButton>
          <Link
            href="/signup"
            className="flex min-h-[44px] w-full items-center justify-center rounded-control text-base font-medium text-sub"
          >
            회원가입
          </Link>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
