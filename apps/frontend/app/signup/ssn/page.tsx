"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { TextField } from "@/components/text-field";
import { deriveBirthDate } from "@/lib/resident-reg-no";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import { useSignupGuard } from "../use-signup-guard";

export default function SignupSsnPage() {
  const router = useRouter();
  const { name, ssnFront, ssnBack, setSsn } = useSignupWizardStore((s) => s);
  const [front, setFront] = useState(ssnFront);
  const [back, setBack] = useState(ssnBack);
  const [error, setError] = useState<string | null>(null);
  const backRef = useRef<HTMLInputElement>(null);

  const filled = front.length === 6 && back.length === 7;

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!filled) return;
    // 가입 요청까지 가서야 거절되지 않게 없는 날짜와 성별 숫자를 여기서 거른다.
    if (!deriveBirthDate(front, back)) {
      setError("주민등록번호를 다시 확인해주세요.");
      return;
    }
    setSsn(front, back);
    router.push("/signup/phone");
  }

  if (!useSignupGuard(!!name)) return null;

  return (
    <MobileScreen>
      <StepProgress step={2} total={SIGNUP_STEPS} />
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle description="데모 서비스예요. 실제 주민등록번호 대신 임의의 번호를 넣어주세요.">
        주민등록번호를 입력해주세요
      </ScreenTitle>
      <form onSubmit={handleSubmit} noValidate className="flex w-full flex-1 flex-col">
        <div className="flex w-full flex-col gap-[12px] px-[24px] pb-[24px]">
          <div className="flex w-full gap-[12px]">
            <TextField
              label="앞 6자리"
              autoFocus
              inputMode="numeric"
              autoComplete="off"
              value={front}
              onChange={(e) => {
                const digits = e.target.value.replace(/\D/g, "").slice(0, 6);
                setFront(digits);
                setError(null);
                if (digits.length === 6) backRef.current?.focus();
              }}
            />
            <TextField
              ref={backRef}
              label="뒤 7자리"
              type="password"
              inputMode="numeric"
              autoComplete="off"
              value={back}
              onChange={(e) => {
                setBack(e.target.value.replace(/\D/g, "").slice(0, 7));
                setError(null);
              }}
            />
          </div>
          <ErrorText>{error}</ErrorText>
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={!filled}>
            다음
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
