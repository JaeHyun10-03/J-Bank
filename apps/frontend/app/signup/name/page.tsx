"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ScreenTitle } from "@/components/screen-parts";
import { StepProgress } from "@/components/step-progress";
import { TextField } from "@/components/text-field";
import { SIGNUP_STEPS, useSignupWizardStore } from "@/lib/signup-wizard-store";
import { useSignupGuard } from "../use-signup-guard";

export default function SignupNamePage() {
  const router = useRouter();
  const savedName = useSignupWizardStore((s) => s.name);
  const setName = useSignupWizardStore((s) => s.setName);
  const [name, setLocalName] = useState(savedName);

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    const trimmed = name.trim();
    if (!trimmed) return;
    setName(trimmed);
    router.push("/signup/ssn");
  }

  if (!useSignupGuard(true)) return null;

  return (
    <MobileScreen>
      <StepProgress step={1} total={SIGNUP_STEPS} />
      <MobileNavBar onBack={() => router.push("/welcome")} />
      <ScreenTitle>이름을 입력해주세요</ScreenTitle>
      <form onSubmit={handleSubmit} noValidate className="flex w-full flex-1 flex-col">
        <div className="w-full px-[24px] pb-[24px]">
          <TextField
            label="이름"
            autoFocus
            autoComplete="name"
            value={name}
            onChange={(e) => setLocalName(e.target.value)}
          />
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={!name.trim()}>
            다음
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
