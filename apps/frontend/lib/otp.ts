"use client";

import { useEffect, useState } from "react";

/** 서버의 인증번호 유효시간과 같다. */
export const OTP_VALIDITY_MS = 3 * 60 * 1000;

/** 지금부터 셌을 때의 만료 시각. 서버 시각과 이 기기의 시계가 달라도 남은 시간이 어긋나지 않게 직접 센다. */
export function otpExpiry(): number {
  return Date.now() + OTP_VALIDITY_MS;
}

/** until까지 남은 초. 1초마다 줄고 0에서 멈춘다. */
export function useSecondsLeft(until: number): number {
  const [seconds, setSeconds] = useState(() => secondsUntil(until));

  useEffect(() => {
    const tick = () => setSeconds(secondsUntil(until));
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [until]);

  return seconds;
}

function secondsUntil(until: number): number {
  return Math.max(0, Math.ceil((until - Date.now()) / 1000));
}

export function formatTimer(seconds: number): string {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}
