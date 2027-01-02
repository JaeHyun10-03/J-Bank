import { useRouter } from "next/navigation";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, InfoRows, ScreenTitle } from "@/components/screen-parts";
import { totalTax, type Payout } from "@/lib/contracts";
import { formatWon } from "@/lib/format";
import { RESUMED_NOTE } from "@/lib/money-request";

/** 계약의 돈을 받은 뒤의 화면. 중도해지와 미지급금 받기가 함께 쓴다. */
export function PayoutResult({
  title,
  payout,
  resumed,
}: {
  title: string;
  payout: Payout;
  resumed: boolean;
}) {
  const router = useRouter();
  const hasInterest = payout.grossInterest !== null && payout.grossInterest !== undefined;
  return (
    <MobileScreen>
      <ScreenTitle className="pt-[56px]" description={resumed ? RESUMED_NOTE : undefined}>
        {title}
      </ScreenTitle>
      <div className="w-full px-[24px] pb-[24px]">
        <InfoRows
          rows={[
            { label: "받은 금액", value: formatWon(payout.totalAmount) },
            { label: "받은 계좌", value: payout.accountNumber },
            { label: "원금", value: formatWon(payout.principal) },
            ...(hasInterest
              ? [
                  { label: "이자(세전)", value: formatWon(payout.grossInterest) },
                  { label: "세금", value: formatWon(totalTax(payout)) },
                ]
              : []),
          ]}
        />
      </div>
      <BottomActions>
        <AppLinkButton variant="secondary" href="/contracts">
          내 가입상품 보기
        </AppLinkButton>
        <AppButton onClick={() => router.replace("/")}>홈으로</AppButton>
      </BottomActions>
    </MobileScreen>
  );
}
