"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { BottomSheet } from "@/components/bottom-sheet";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { PayoutResult } from "@/components/payout-result";
import {
  BottomActions,
  ErrorText,
  InfoRows,
  ScreenTitle,
  StateText,
} from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { totalTax } from "@/lib/contracts";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatWon } from "@/lib/format";
import { formatRate } from "@/lib/products";
import { usePayoutRequest } from "@/lib/use-payout-request";
import type { components } from "@/types/api";

type ApiResponseQuote = components["schemas"]["ApiResponseTerminationQuoteResponse"];

export default function ContractTerminatePage() {
  const { contractNumber } = useParams<{ contractNumber: string }>();
  const router = useRouter();
  const path = `/contracts/${contractNumber}/termination`;
  const [asking, setAsking] = useState(false);

  const quoteQuery = useQuery({
    queryKey: ["termination-quote", contractNumber],
    queryFn: async () => (await apiClient.get<ApiResponseQuote>(path)).data.data,
    // 금액은 날마다 달라진다. 화면을 열 때마다 새로 받되, 보고 있는 동안에는 저절로 바꾸지 않는다.
    staleTime: 0,
    gcTime: 0,
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
    retry: false,
  });
  const quote = quoteQuery.data;
  const { submit, submitting, result, onScreen, notice } = usePayoutRequest(path, {
    expectedTotalAmount: quote?.totalAmount,
  });

  async function confirm() {
    setAsking(false);
    const code = await submit();
    // 자정을 넘겨 금액이 달라졌다. 새 금액을 보여 주고 고객이 다시 정하게 한다.
    if (code === "PRD_006_PAYOUT_AMOUNT_CHANGED") await quoteQuery.refetch();
  }

  if (result) {
    return <PayoutResult title="중도해지가 끝났어요" {...result} />;
  }

  const leave = () => {
    onScreen.current = false;
    router.push("/contracts");
  };

  if (!quote || quoteQuery.isRefetchError) {
    const error = getApiError(quoteQuery.error);
    return (
      <MobileScreen>
        <MobileNavBar onBack={leave} />
        <ScreenTitle>중도해지</ScreenTitle>
        {quoteQuery.isError ? (
          <ErrorText className="px-[24px]">
            {error?.code === "ACC_009_ACCOUNT_STATUS_INVALID"
              ? "가입 계좌가 정지·휴면·해지 상태라 중도해지할 수 없습니다."
              : error?.code
                ? resolveDomainError(error).message
                : "해지하면 받을 금액을 불러오지 못했습니다. 잠시 후 다시 시도해주세요."}
          </ErrorText>
        ) : (
          <StateText>불러오는 중...</StateText>
        )}
        <BottomActions>
          <AppLinkButton variant="secondary" href="/contracts">
            내 가입상품 보기
          </AppLinkButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  const difference = Number(quote.maturityTotalAmount) - Number(quote.totalAmount);

  return (
    <MobileScreen>
      <MobileNavBar onBack={leave} backDisabled={submitting} />
      <ScreenTitle description="만기 전에 해지하면 낮은 금리로 이자를 계산해요.">중도해지</ScreenTitle>
      <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
        <div className="grid w-full grid-cols-[repeat(auto-fit,minmax(8.5rem,1fr))] gap-[8px]">
          <AmountCard label="지금 해지하면" amount={quote.totalAmount} />
          <AmountCard label="만기까지 두면" amount={quote.maturityTotalAmount} />
        </div>
        {difference > 0 ? (
          <p className="break-keep text-base text-ink">
            지금 해지하면 만기까지 둘 때보다 {formatWon(difference)} 덜 받아요.
          </p>
        ) : null}
        <InfoRows
          rows={[
            { label: "원금", value: formatWon(quote.principal) },
            { label: "맡긴 날", value: `${quote.heldDays}일` },
            { label: "적용 금리", value: formatRate(quote.appliedRate) },
            { label: "이자(세전)", value: formatWon(quote.grossInterest) },
            { label: "세금", value: formatWon(totalTax(quote)) },
            { label: "받을 계좌", value: quote.accountNumber },
          ]}
        />
        <ErrorText>{notice}</ErrorText>
      </div>
      <BottomActions>
        <AppButton
          variant="danger"
          disabled={submitting || quoteQuery.isFetching}
          onClick={() => setAsking(true)}
        >
          {submitting ? "처리 중..." : "중도해지하기"}
        </AppButton>
      </BottomActions>
      {asking ? (
        <BottomSheet title="정말 해지하시겠어요?" onClose={() => setAsking(false)}>
          <p className="break-keep pb-[24px] text-base text-sub">
            {formatWon(quote.totalAmount)}을 {quote.accountNumber} 계좌에 바로 넣어드려요. 해지한 상품은
            되돌릴 수 없어요.
          </p>
          <AppButton variant="danger" onClick={confirm}>
            해지할게요
          </AppButton>
        </BottomSheet>
      ) : null}
    </MobileScreen>
  );
}

function AmountCard({ label, amount }: { label: string; amount: number | undefined }) {
  return (
    <div className="flex flex-col gap-[4px] rounded-control bg-panel p-[16px]">
      <p className="text-sm text-sub">{label}</p>
      <p className="text-lg font-bold text-ink [overflow-wrap:anywhere]">{formatWon(amount)}</p>
    </div>
  );
}
