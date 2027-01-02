"use client";

import {
  ArrowDownToLine,
  Calendar,
  CirclePlus,
  FileText,
  LogOut,
  PiggyBank,
  ReceiptText,
  Send,
} from "lucide-react";
import { BottomTabBar } from "@/components/bottom-tab-bar";
import { MenuButton, MenuLink, MenuSection } from "@/components/menu-list";
import { MobileScreen } from "@/components/mobile-screen";
import { ScreenTitle } from "@/components/screen-parts";
import { TRADABLE_STATUSES, useMyAccounts } from "@/lib/my-accounts";
import { useLogout } from "@/lib/use-logout";

/** 전체 메뉴. 실제로 동작하는 기능만 둔다. */
export default function MenuPage() {
  const logout = useLogout();
  // 이체와 가져오기는 계좌에서 시작한다. 홈과 같은 대표 계좌를 쓰고, 거래할 계좌가 없으면 보이지 않는다.
  const primaryId = useMyAccounts(TRADABLE_STATUSES).data?.[0]?.accountId;

  return (
    <MobileScreen className="bg-page">
      <ScreenTitle className="pt-[20px]">전체</ScreenTitle>
      <div className="flex w-full flex-col gap-[12px] px-[16px] pb-[24px]">
        <MenuSection title="이체">
          {primaryId ? (
            <>
              <MenuLink href={`/accounts/${primaryId}/transfer`} Icon={Send} label="이체하기" />
              <MenuLink
                href={`/accounts/${primaryId}/pull`}
                Icon={ArrowDownToLine}
                label="가져오기"
              />
            </>
          ) : null}
          <MenuLink href="/scheduled-transfers" Icon={Calendar} label="예약·자동이체" />
          <MenuLink href="/history" Icon={ReceiptText} label="거래내역" />
        </MenuSection>
        <MenuSection title="계좌·상품">
          <MenuLink href="/accounts/open" Icon={CirclePlus} label="계좌 개설" />
          <MenuLink href="/products" Icon={PiggyBank} label="예적금 상품" />
          <MenuLink href="/contracts" Icon={FileText} label="내 가입상품" />
        </MenuSection>
        <MenuSection title="설정">
          <MenuButton onClick={logout} Icon={LogOut} label="로그아웃" />
        </MenuSection>
      </div>
      <BottomTabBar active="전체" />
    </MobileScreen>
  );
}
