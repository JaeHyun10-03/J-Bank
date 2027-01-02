"use client";

import { AppButton } from "@/components/app-button";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ScreenTitle } from "@/components/screen-parts";

/** 비밀번호를 여러 번 틀려 잠긴 계정. 서버는 30분 뒤에 스스로 푼다. */
export function LockedNotice({ onBack }: { onBack: () => void }) {
  return (
    <MobileScreen>
      <ScreenTitle
        className="pt-[56px]"
        description="비밀번호를 여러 번 틀려 계정을 보호하고 있어요. 30분 뒤에 다시 로그인해주세요."
      >
        계정이 잠겼습니다
      </ScreenTitle>
      <BottomActions>
        <AppButton onClick={onBack}>로그인 화면으로</AppButton>
      </BottomActions>
    </MobileScreen>
  );
}
