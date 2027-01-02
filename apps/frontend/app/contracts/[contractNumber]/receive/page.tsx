"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { AccountRow } from "@/components/account-row";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { BottomSheet } from "@/components/bottom-sheet";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { PayoutResult } from "@/components/payout-result";
import { BottomActions, ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { useUnpaidContracts } from "@/lib/contracts";
import { formatWon } from "@/lib/format";
import { TRADABLE_STATUSES, useMyAccounts, type MyAccount } from "@/lib/my-accounts";
import { usePayoutRequest } from "@/lib/use-payout-request";

export default function UnpaidReceivePage() {
  const { contractNumber } = useParams<{ contractNumber: string }>();
  const router = useRouter();
  const unpaidQuery = useUnpaidContracts();
  const accountsQuery = useMyAccounts(TRADABLE_STATUSES);
  const [account, setAccount] = useState<MyAccount | null>(null);
  const [asking, setAsking] = useState(false);
  const { submit, submitting, result, onScreen, notice } = usePayoutRequest(
    `/contracts/${contractNumber}/unpaid-payout`,
    { accountNumber: account?.accountNumber },
  );

  if (result) {
    return <PayoutResult title="받지 못한 돈을 넣어드렸어요" {...result} />;
  }

  const leave = () => {
    onScreen.current = false;
    router.push("/contracts");
  };
  const contract = unpaidQuery.data?.find((c) => c.contractNumber === contractNumber);

  if (!contract) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={leave} />
        <ScreenTitle>받지 못한 돈</ScreenTitle>
        {unpaidQuery.isError ? (
          <ErrorText className="px-[24px]">받지 못한 돈을 불러오지 못했습니다.</ErrorText>
        ) : unpaidQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : (
          <StateText>이 상품에는 받지 못한 돈이 없어요.</StateText>
        )}
        <BottomActions>
          <AppLinkButton variant="secondary" href="/contracts">
            내 가입상품 보기
          </AppLinkButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar onBack={leave} backDisabled={submitting} />
      <ScreenTitle
        description={`${contract.productName}의 만기 금액 ${formatWon(contract.receivableAmount)}을 받아요.`}
      >
        어느 계좌로 받을까요?
      </ScreenTitle>
      <div className="flex w-full flex-col px-[24px] pb-[24px]">
        <ErrorText className="pb-[12px]">{notice}</ErrorText>
        {submitting ? (
          <StateText>처리 중...</StateText>
        ) : accountsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : accountsQuery.isError ? (
          <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
        ) : accountsQuery.data.length === 0 ? (
          <>
            <StateText>받을 수 있는 계좌가 없습니다.</StateText>
            <AppLinkButton href="/accounts/open">계좌 개설하기</AppLinkButton>
          </>
        ) : (
          accountsQuery.data.map((a) => (
            <AccountRow
              key={a.accountId}
              account={a}
              onSelect={(selected) => {
                setAccount(selected);
                setAsking(true);
              }}
            />
          ))
        )}
      </div>
      {asking && account ? (
        <BottomSheet title="이 계좌로 받을까요?" onClose={() => setAsking(false)}>
          <p className="break-keep pb-[24px] text-base text-sub">
            {formatWon(contract.receivableAmount)}을 {account.accountNumber} 계좌에 바로 넣어드려요.
          </p>
          <AppButton
            onClick={() => {
              setAsking(false);
              void submit();
            }}
          >
            받을게요
          </AppButton>
        </BottomSheet>
      ) : null}
    </MobileScreen>
  );
}
