"use client";

import { useState } from "react";
import Link from "next/link";
import { Calendar, Copy, FileText, Landmark } from "lucide-react";
import { AppLinkButton } from "@/components/app-button";
import { BottomTabBar } from "@/components/bottom-tab-bar";
import { MenuLink } from "@/components/menu-list";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { useAuthStore } from "@/lib/auth-store";
import { formatWon, isPositiveAmount } from "@/lib/format";
import { useMyAccounts, VISIBLE_STATUSES, type MyAccount } from "@/lib/my-accounts";

/** 거래할 수 없는 계좌에만 붙인다. 정상 계좌는 라벨 없이 이체 버튼을 보인다. */
const BLOCKED_LABEL: Record<string, string> = { SUSPENDED: "정지", DORMANT: "휴면" };

export default function HomePage() {
  const customerId = useAuthStore((state) => state.customerId);
  const name = useAuthStore((state) => state.name);
  const { data, isLoading, isError } = useMyAccounts(VISIBLE_STATUSES);

  const accounts = data ?? [];
  // 거래할 수 없는 계좌가 대표가 되면 입금·이체가 모두 거절된다.
  const primary = accounts.find((account) => account.status === "ACTIVE");
  const others = accounts.filter((account) => account !== primary);

  return (
    <MobileScreen className="bg-page">
      <ScreenTitle className="pt-[20px]" description={name ? `${name}님, 안녕하세요` : undefined}>
        홈
      </ScreenTitle>

      <div className="flex w-full flex-1 flex-col gap-[12px] px-[16px] pb-[24px]">
        {!customerId ? (
          <StateText>로그인이 필요합니다.</StateText>
        ) : isLoading ? (
          <StateText>불러오는 중...</StateText>
        ) : isError ? (
          <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
        ) : (
          <>
            {primary ? (
              <PrimaryAccountCard account={primary} />
            ) : (
              <OpenAccountCard
                message={
                  accounts.length > 0
                    ? "거래할 수 있는 계좌가 없습니다."
                    : "보유한 계좌가 없습니다."
                }
              />
            )}
            {others.length > 0 ? (
              <section className="w-full rounded-card bg-white p-[20px]">
                <h2 className="pb-[8px] text-lg font-bold text-ink">다른 계좌</h2>
                <ul className="flex w-full flex-col gap-[8px]">
                  {others.map((account) => (
                    <OtherAccountRow key={account.accountId} account={account} />
                  ))}
                </ul>
              </section>
            ) : null}
            <section className="w-full rounded-card bg-white px-[20px] py-[8px]">
              <MenuLink href="/scheduled-transfers" Icon={Calendar} label="예약·자동이체" />
              <MenuLink href="/contracts" Icon={FileText} label="내 가입상품" />
            </section>
          </>
        )}
      </div>

      <BottomTabBar active="홈" />
    </MobileScreen>
  );
}

function PrimaryAccountCard({ account }: { account: MyAccount }) {
  const [notice, setNotice] = useState("");

  async function copyAccountNumber() {
    try {
      await navigator.clipboard.writeText(account.accountNumber ?? "");
      setNotice("계좌번호를 복사했어요");
    } catch {
      // 권한을 막았거나 보안 연결이 아니면 복사할 수 없다.
      setNotice("복사하지 못했어요. 계좌번호를 직접 옮겨 적어주세요.");
    }
  }

  return (
    <section className="flex w-full flex-col gap-[12px] rounded-card bg-white p-[20px]">
      <div className="flex w-full items-center justify-between gap-[8px]">
        <Link
          href={`/accounts/${account.accountId}`}
          className="flex min-h-[44px] items-center rounded-control text-base font-medium text-sub"
        >
          입출금통장 {account.accountNumber}
        </Link>
        <button
          type="button"
          aria-label="계좌번호 복사"
          onClick={copyAccountNumber}
          className="flex size-[44px] shrink-0 items-center justify-center rounded-control"
        >
          <Copy className="size-[18px] text-sub" strokeWidth={1.8} aria-hidden />
        </button>
      </div>
      <p role="status" className="text-sm text-sub empty:hidden">
        {notice}
      </p>
      <p className="text-3xl font-bold text-ink [overflow-wrap:anywhere]">
        {formatWon(account.balance)}
      </p>
      {isPositiveAmount(account.holdAmount) ? (
        <p className="text-sm text-sub">
          출금 가능 {formatWon(account.availableBalance)} (지급정지 {formatWon(account.holdAmount)})
        </p>
      ) : null}
      <div className="grid w-full grid-cols-[repeat(auto-fit,minmax(8rem,1fr))] gap-[8px]">
        <AppLinkButton variant="secondary" href={`/accounts/${account.accountId}/pull`}>
          가져오기
        </AppLinkButton>
        <AppLinkButton href={`/accounts/${account.accountId}/transfer`}>이체하기</AppLinkButton>
      </div>
    </section>
  );
}

function OtherAccountRow({ account }: { account: MyAccount }) {
  return (
    <li className="flex w-full items-center gap-[12px]">
      <Link
        href={`/accounts/${account.accountId}`}
        className="flex min-h-[56px] min-w-0 flex-1 items-center gap-[12px] rounded-control"
      >
        <span className="flex size-[40px] shrink-0 items-center justify-center rounded-full bg-point-soft">
          <Landmark className="size-[18px] text-brand" strokeWidth={1.8} aria-hidden />
        </span>
        <span className="flex min-w-0 flex-col">
          <span className="text-sm text-sub">{account.accountNumber}</span>
          <span className="text-lg font-bold text-ink">{formatWon(account.balance)}</span>
        </span>
      </Link>
      {account.status === "ACTIVE" ? (
        <Link
          href={`/accounts/${account.accountId}/transfer`}
          className="flex min-h-[44px] shrink-0 items-center rounded-control bg-page px-[16px] text-base font-medium text-ink"
        >
          이체
        </Link>
      ) : (
        <span className="shrink-0 rounded-full bg-page px-[10px] py-[4px] text-sm font-medium text-sub">
          {BLOCKED_LABEL[account.status ?? ""] ?? account.status}
        </span>
      )}
    </li>
  );
}

function OpenAccountCard({ message }: { message: string }) {
  return (
    <section className="flex w-full flex-col gap-[16px] rounded-card bg-white p-[20px]">
      <p className="text-center text-base text-sub">{message}</p>
      <AppLinkButton href="/accounts/open">계좌 개설하기</AppLinkButton>
    </section>
  );
}
