"use client";

import { useParams, useRouter } from "next/navigation";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { ScreenTitle } from "@/components/screen-parts";
import { TransactionHistory } from "@/components/transaction-history";

export default function TransactionsPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>거래내역</ScreenTitle>
      <div className="flex w-full flex-1 flex-col gap-[20px] px-[24px] pb-[24px]">
        <TransactionHistory accountId={accountId} />
      </div>
    </MobileScreen>
  );
}
