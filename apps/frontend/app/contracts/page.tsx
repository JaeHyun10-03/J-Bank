"use client";

import { useRouter } from "next/navigation";
import { useInfiniteQuery } from "@tanstack/react-query";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { ErrorText, InfoRows, ScreenTitle, StateText } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import {
  contractsKey,
  totalTax,
  useUnpaidContracts,
  type Contract,
} from "@/lib/contracts";
import { formatDateTime, formatWon } from "@/lib/format";
import { formatRate } from "@/lib/products";
import type { components } from "@/types/api";

type ApiResponseContracts =
  components["schemas"]["ApiResponsePageResponseContractSummaryResponse"];

const STATUS_LABEL: Record<string, string> = {
  ACTIVE: "가입 중",
  MATURED: "만기",
  TERMINATED: "해지",
};

export default function MyContractsPage() {
  const router = useRouter();
  const customerId = useAuthStore((state) => state.customerId);
  const unpaidQuery = useUnpaidContracts();

  const contractsQuery = useInfiniteQuery({
    queryKey: contractsKey(customerId),
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      const response = await apiClient.get<ApiResponseContracts>(
        `/customers/${customerId}/contracts`,
        { params: { page: pageParam, size: 20 } },
      );
      return response.data.data;
    },
    getNextPageParam: (last) => {
      const next = (last?.page ?? 0) + 1;
      return next < (last?.totalPages ?? 0) ? next : undefined;
    },
    enabled: !!customerId,
  });
  const contracts = (contractsQuery.data?.pages ?? []).flatMap((page) => page?.content ?? []);

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>내 가입상품</ScreenTitle>
      <div className="flex w-full flex-col gap-[28px] px-[24px] pb-[24px]">
        {unpaidQuery.isError ? (
          <ErrorText>받지 못한 돈이 있는지 확인하지 못했습니다. 잠시 후 다시 열어주세요.</ErrorText>
        ) : null}
        {unpaidQuery.data?.map((contract) => (
          <UnpaidNotice key={contract.contractNumber} contract={contract} />
        ))}
        {contractsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : contractsQuery.isError && contracts.length === 0 ? (
          <ErrorText>가입상품을 불러오지 못했습니다.</ErrorText>
        ) : contracts.length === 0 ? (
          <StateText>가입한 상품이 없어요</StateText>
        ) : (
          contracts.map((contract) => (
            <ContractSection key={contract.contractNumber} contract={contract} />
          ))
        )}
        {contractsQuery.hasNextPage ? (
          <AppButton
            variant="secondary"
            disabled={contractsQuery.isFetchingNextPage}
            onClick={() => contractsQuery.fetchNextPage()}
          >
            더 보기
          </AppButton>
        ) : null}
      </div>
    </MobileScreen>
  );
}

/** 만기가 지났는데 받지 못한 돈. 목록의 어디에 있든 맨 위에서 알린다. */
function UnpaidNotice({ contract }: { contract: Contract }) {
  return (
    <section
      aria-label="받지 못한 돈"
      className="flex w-full flex-col gap-[12px] rounded-card bg-point-soft p-[20px]"
    >
      <h2 className="break-keep text-lg font-bold text-ink">
        받지 못한 돈 {formatWon(contract.receivableAmount)}이 있어요
      </h2>
      <p className="break-keep text-sm text-sub">
        {contract.productName}의 만기 금액이에요. 받을 계좌를 고르면 바로 넣어드려요.
      </p>
      <AppLinkButton href={`/contracts/${contract.contractNumber}/receive`}>
        받을 계좌 고르기
      </AppLinkButton>
    </section>
  );
}

function ContractSection({ contract }: { contract: Contract }) {
  const waiting = contract.status === "ACTIVE" && !contract.payoutIssue;
  return (
    <section className="flex w-full flex-col gap-[8px]">
      <div className="flex items-baseline justify-between gap-[12px]">
        <h2 className="text-lg font-bold text-ink">{contract.productName}</h2>
        <p className="shrink-0 text-sm font-semibold text-sub">
          {STATUS_LABEL[contract.status ?? ""] ?? contract.status}
        </p>
      </div>
      <InfoRows rows={contractRows(contract)} />
      {contract.payoutIssue === "ON_HOLD" ? (
        <p className="break-keep text-sm text-danger">
          가입금을 확인해야 해서 지급을 보류하고 있어요. 고객센터에 문의해주세요.
        </p>
      ) : waiting && contract.accountStatus === "CLOSED" ? (
        <p className="break-keep text-sm text-sub">
          가입 계좌가 해지돼 있어요. 만기일부터 이 화면에서 다른 내 계좌로 받을 수 있어요.
        </p>
      ) : waiting ? (
        <AppLinkButton
          variant="secondary"
          href={`/contracts/${contract.contractNumber}/terminate`}
        >
          중도해지
        </AppLinkButton>
      ) : null}
    </section>
  );
}

/** 계약에 있는 값만 보인다. 기록이 없는 예전 계약의 금액을 짐작해 채우지 않는다. */
function contractRows(contract: Contract) {
  const { payout, payoutIssue, receivableAmount } = contract;
  const rows: { label: string; value: React.ReactNode }[] = [
    { label: "가입금액", value: formatWon(contract.subscriptionAmount) },
    { label: "계약번호", value: contract.contractNumber },
    { label: "가입일", value: formatDateTime(contract.subscribedAt) },
    { label: "만기일", value: formatDateTime(contract.maturityAt) },
  ];
  if (contract.interestRate) {
    rows.push({ label: "가입 금리", value: formatRate(contract.interestRate) });
  }
  if (receivableAmount) {
    rows.push({
      label: payoutIssue === "UNPAID" ? "받지 못한 금액" : "만기에 받을 금액(세후)",
      value: formatWon(receivableAmount),
    });
  }
  if (payout) {
    if (payout.grossInterest === null || payout.grossInterest === undefined) {
      // 이자는 예전에 지급했다. 0원으로 적으면 이자를 못 받은 것으로 읽힌다.
      rows.push({ label: "지급 내용", value: "원금만 지급" });
    } else {
      rows.push(
        { label: "적용 금리", value: formatRate(payout.appliedRate) },
        { label: "이자(세전)", value: formatWon(payout.grossInterest) },
        { label: "세금", value: formatWon(totalTax(payout)) },
      );
    }
    rows.push(
      { label: "받은 금액", value: formatWon(payout.totalAmount) },
      { label: "받은 계좌", value: payout.accountNumber },
      { label: "받은 날", value: formatDateTime(payout.paidAt) },
    );
  }
  return rows;
}
