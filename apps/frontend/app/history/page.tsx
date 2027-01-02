"use client";

import { useState } from "react";
import { AppLinkButton } from "@/components/app-button";
import { BottomTabBar } from "@/components/bottom-tab-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { SelectField } from "@/components/text-field";
import { TransactionHistory } from "@/components/transaction-history";
import { useMyAccounts, VISIBLE_STATUSES } from "@/lib/my-accounts";

/** 내역 탭. 계좌를 고르면 그 계좌의 거래내역을 보인다. 정지·휴면 계좌의 내역도 볼 수 있다. */
export default function HistoryPage() {
  const accountsQuery = useMyAccounts(VISIBLE_STATUSES);
  const [chosenId, setChosenId] = useState<string | null>(null);
  const accounts = accountsQuery.data ?? [];
  const selected =
    accounts.find((a) => a.accountId === chosenId) ??
    accounts.find((a) => a.status === "ACTIVE") ??
    accounts[0];

  return (
    <MobileScreen>
      <ScreenTitle className="pt-[20px]">내역</ScreenTitle>
      <div className="flex w-full flex-1 flex-col gap-[20px] px-[24px] pb-[24px]">
        {accountsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : accountsQuery.isError ? (
          <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
        ) : !selected?.accountId ? (
          <>
            <StateText>보유한 계좌가 없습니다.</StateText>
            <AppLinkButton href="/accounts/open">계좌 개설하기</AppLinkButton>
          </>
        ) : (
          <>
            <SelectField
              label="계좌"
              value={selected.accountId}
              onChange={(e) => setChosenId(e.target.value)}
            >
              {accounts.map((account) => (
                <option key={account.accountId} value={account.accountId}>
                  입출금통장 {account.accountNumber}
                </option>
              ))}
            </SelectField>
            <TransactionHistory accountId={selected.accountId} />
          </>
        )}
      </div>
      <BottomTabBar active="내역" />
    </MobileScreen>
  );
}
