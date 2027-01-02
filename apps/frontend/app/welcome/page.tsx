import Link from "next/link";
import { AppLinkButton } from "@/components/app-button";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions } from "@/components/screen-parts";

export default function WelcomePage() {
  return (
    <MobileScreen>
      <div className="flex w-full flex-1 flex-col items-center justify-center gap-[12px] px-[24px] text-center">
        <h1 className="text-4xl font-extrabold tracking-tight text-brand">J-Bank</h1>
        <p className="break-keep text-base text-sub">가입부터 송금, 예약이체까지 한 번에</p>
      </div>
      <BottomActions>
        <AppLinkButton href="/signup/name">제이뱅크 시작하기</AppLinkButton>
        <Link
          href="/login"
          className="flex min-h-[44px] w-full items-center justify-center rounded-control text-base font-medium text-sub"
        >
          이미 계좌가 있으신가요?
        </Link>
      </BottomActions>
    </MobileScreen>
  );
}
