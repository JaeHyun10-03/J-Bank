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
import { formatRate } from "@/lib/products";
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

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle description="가입할 때 한 번 넣고, 만기에 원금과 이자를 같은 계좌로 받아요.">
        {product.productName}
      </ScreenTitle>
      <div className="w-full px-[24px] pb-[24px]">
        <InfoRows
          rows={[
            { label: "금리", value: formatRate(product.interestRate) },
            { label: "가입 기간", value: `${product.contractPeriodMonths}개월` },
            { label: "최소 가입금액", value: formatWon(product.minSubscriptionAmount) },
          ]}
        />
      </div>
      <BottomActions>
        <AppLinkButton href={`/products/${productCode}/subscribe`}>가입하기</AppLinkButton>
      </BottomActions>
    </MobileScreen>
  );
}
