"use client";

import Link from "next/link";
import { FileText } from "lucide-react";
import { BottomTabBar } from "@/components/bottom-tab-bar";
import { MenuLink } from "@/components/menu-list";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { formatWon } from "@/lib/format";
import { formatRate, useProducts } from "@/lib/products";

/** 상품 탭. 서버가 파는 예적금만 보인다. */
export default function ProductListPage() {
  const productsQuery = useProducts();

  return (
    <MobileScreen className="bg-page">
      <ScreenTitle className="pt-[20px]">상품</ScreenTitle>
      <div className="flex w-full flex-col gap-[12px] px-[16px] pb-[24px]">
        <section className="w-full rounded-card bg-white px-[20px] py-[16px]">
          <h2 className="text-lg font-bold text-ink">예적금</h2>
          {productsQuery.isPending ? (
            <StateText>불러오는 중...</StateText>
          ) : productsQuery.isError ? (
            <ErrorText className="py-[16px]">상품을 불러오지 못했습니다.</ErrorText>
          ) : productsQuery.data.length === 0 ? (
            <StateText>지금 가입할 수 있는 상품이 없어요.</StateText>
          ) : (
            <ul>
              {productsQuery.data.map((product) => (
                <li key={product.productCode} className="border-b border-line last:border-none">
                  <Link
                    href={`/products/${product.productCode}`}
                    className="flex w-full flex-wrap items-center justify-between gap-x-[12px] gap-y-[4px] rounded-control py-[16px]"
                  >
                    <span className="flex flex-col gap-[2px]">
                      <span className="text-base font-semibold text-ink">
                        {product.productName}
                      </span>
                      <span className="text-sm text-sub">
                        {product.contractPeriodMonths}개월 ·{" "}
                        {formatWon(product.minSubscriptionAmount)}부터
                      </span>
                    </span>
                    <span className="text-lg font-bold text-point">
                      {formatRate(product.interestRate)}
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </section>
        <section className="w-full rounded-card bg-white px-[20px] py-[8px]">
          <MenuLink href="/contracts" Icon={FileText} label="내 가입상품" />
        </section>
      </div>
      <BottomTabBar active="상품" />
    </MobileScreen>
  );
}
