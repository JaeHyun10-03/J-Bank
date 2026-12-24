"use client";

import { Check } from "lucide-react";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, InfoRows, ScreenTitle } from "@/components/screen-parts";
import { formatWon } from "@/lib/format";
import { RESUMED_NOTE } from "@/lib/money-request";

export type TransferResult = {
  recipientName: string;
  toAccountNumber: string;
  amount: number;
  balanceAfter: number | undefined;
  /** 앞서 응답이 끊겼던 이체를 이어 간 결과인지. */
  resumed?: boolean;
};

/** 이체가 끝난 화면. 바로 끝난 이체와 인증번호를 거친 이체가 함께 쓴다. */
export function TransferCompleteCard({
  accountId,
  result,
  onConfirm,
}: {
  accountId: string;
  result: TransferResult;
  onConfirm: () => void;
}) {
  return (
    <MobileScreen>
      <div className="w-full px-[24px] pt-[56px]">
        <Check className="size-[40px] text-brand" strokeWidth={3} aria-hidden />
      </div>
      <ScreenTitle description={result.resumed ? RESUMED_NOTE : undefined}>
        {result.recipientName}님에게
        <br />
        {formatWon(result.amount)}을 보냈어요
      </ScreenTitle>
      <div className="w-full px-[24px] pb-[24px]">
        <InfoRows
          rows={[
            { label: "받는 계좌", value: result.toAccountNumber },
            { label: "남은 잔액", value: formatWon(result.balanceAfter) },
          ]}
        />
      </div>
      <BottomActions>
        <AppLinkButton variant="secondary" href={`/accounts/${accountId}/transfer`}>
          추가이체
        </AppLinkButton>
        <AppButton onClick={onConfirm}>확인</AppButton>
      </BottomActions>
    </MobileScreen>
  );
}
