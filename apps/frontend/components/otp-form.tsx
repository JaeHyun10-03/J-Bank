"use client";

import { useState } from "react";
import { formatTimer, useSecondsLeft } from "@/lib/otp";
import { AppButton } from "@/components/app-button";
import { BottomActions, ErrorText } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";

const CODE_LENGTH = 6;

/** 데모 환경에서만 보인다. 대신 입력해 주지 않아 실제 인증과 같은 순서를 밟는다. */
export function DemoOtpNote({ code }: { code: string }) {
  if (!code) return null;
  return (
    <div role="note" className="w-full rounded-control bg-point-soft px-[20px] py-[14px]">
      <p className="text-base font-semibold text-ink">데모용 인증번호 {code}</p>
      <p className="mt-[4px] break-keep text-sm text-sub">
        실제 문자는 보내지 않습니다. 체험을 위해 화면에 보여드려요.
      </p>
    </div>
  );
}

/**
 * 인증번호 입력칸과 확인 버튼. 가입·이체·예약이체가 함께 쓴다.
 * 시간이 지나거나 서버가 인증을 버리면(expired) 확인 대신 다시 시작하는 버튼을 보인다.
 */
export function OtpForm({
  expiresAt,
  demoOtpCode,
  expired = false,
  error,
  expiredMessage,
  restartLabel,
  restartDisabled = false,
  onRestart,
  onSubmit,
  children,
  extra,
}: {
  expiresAt: number;
  demoOtpCode: string;
  expired?: boolean;
  error: string | null;
  expiredMessage: string;
  restartLabel: string;
  restartDisabled?: boolean;
  onRestart: () => void;
  onSubmit: (otpCode: string) => Promise<void>;
  /** 입력칸 위에 보일 내용. */
  children?: React.ReactNode;
  /** 입력칸 아래에 보일 것(다시 받기 버튼 등). 시간이 지나면 아래 버튼이 대신한다. */
  extra?: React.ReactNode;
}) {
  const [otpCode, setOtpCode] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const secondsLeft = useSecondsLeft(expiresAt);
  const over = expired || secondsLeft <= 0;

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (over || submitting || otpCode.length !== CODE_LENGTH) return;
    setSubmitting(true);
    try {
      await onSubmit(otpCode);
    } finally {
      setOtpCode("");
      setSubmitting(false);
    }
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="flex w-full flex-1 flex-col">
      <div className="flex w-full flex-col gap-[16px] px-[24px] pb-[24px]">
        {children}
        <TextField
          label="인증번호"
          autoFocus
          inputMode="numeric"
          autoComplete="one-time-code"
          placeholder="숫자 6자리"
          value={otpCode}
          disabled={over}
          onChange={(e) => setOtpCode(e.target.value.replace(/\D/g, "").slice(0, CODE_LENGTH))}
          trailing={
            <span className="text-sm font-semibold text-danger" aria-label="남은 시간">
              {formatTimer(over ? 0 : secondsLeft)}
            </span>
          }
        />
        {over ? null : <DemoOtpNote code={demoOtpCode} />}
        <ErrorText>{over ? expiredMessage : error}</ErrorText>
        {over ? null : extra}
      </div>
      <BottomActions>
        {over ? (
          <AppButton disabled={restartDisabled} onClick={onRestart}>{restartLabel}</AppButton>
        ) : (
          <AppButton type="submit" disabled={submitting || otpCode.length !== CODE_LENGTH}>
            확인
          </AppButton>
        )}
      </BottomActions>
    </form>
  );
}
