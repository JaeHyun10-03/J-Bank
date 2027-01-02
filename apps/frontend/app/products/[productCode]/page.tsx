"use client";

import { useRouter } from "next/navigation";
import { AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import {
  BottomActions,
  ErrorText,
  InfoRows,
  ScreenTitle,
  StateText,
} from "@/components/screen-parts";
import { formatWon } from "@/lib/format";
import { earlyTerminationRows, formatRate } from "@/lib/products";
import { useProduct } from "./use-product";

export default function ProductDetailPage() {
  const router = useRouter();
  const { productCode, product, isError } = useProduct();

  if (!product) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => router.back()} />
        {isError ? (
          <ErrorText className="px-[24px]">상품을 불러오지 못했습니다.</ErrorText>
        ) : (
          <StateText>불러오는 중...</StateText>
        )}
      </MobileScreen>
    );
  }

  const taxPercent = (Number(product.interestTaxRate ?? 0) * 100).toLocaleString("ko-KR");

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle description="가입할 때 한 번 넣고, 만기에 원금과 세금을 뗀 이자를 같은 계좌로 받아요.">
        {product.productName}
      </ScreenTitle>
      <div className="flex w-full flex-col gap-[24px] px-[24px] pb-[24px]">
        <InfoRows
          rows={[
            { label: "금리", value: formatRate(product.interestRate) },
            { label: "가입 기간", value: `${product.contractPeriodMonths}개월` },
            { label: "최소 가입금액", value: formatWon(product.minSubscriptionAmount) },
            { label: "이자에서 떼는 세금", value: `${taxPercent}%` },
          ]}
        />
        <section className="flex w-full flex-col gap-[8px]">
          <h2 className="text-lg font-bold text-ink">만기 전에 해지하면</h2>
          <p className="break-keep text-sm text-sub">
            맡긴 기간에 따라 아래의 낮은 금리로 이자를 계산해요. 만기일 전날까지 해지할 수 있어요.
          </p>
          <InfoRows rows={earlyTerminationRows(product.earlyTerminationRates)} />
        </section>
      </div>
      <BottomActions>
        <AppLinkButton href={`/products/${productCode}/subscribe`}>가입하기</AppLinkButton>
      </BottomActions>
    </MobileScreen>
  );
}
