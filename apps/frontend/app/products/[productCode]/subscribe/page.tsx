"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { AccountRow } from "@/components/account-row";
import { AmountForm } from "@/components/amount-form";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import {
  BottomActions,
  ErrorText,
  InfoRows,
  ScreenTitle,
  StateText,
} from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { formatWon } from "@/lib/format";
import {
  moneyErrorMessage,
  RESUMED_NOTE,
  UNRESOLVED_NOTICE,
  useMoneyRequest,
} from "@/lib/money-request";
import { TRADABLE_STATUSES, useMyAccounts, type MyAccount } from "@/lib/my-accounts";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import type { components } from "@/types/api";
import { useProduct } from "../use-product";

type ApiResponseSubscribe = components["schemas"]["ApiResponseProductSubscribeResponse"];

export default function ProductSubscribePage() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const refreshAfterTransfer = useRefreshAfterTransfer(queryClient);
  const { productCode, product, isError } = useProduct();
  const accountsQuery = useMyAccounts(TRADABLE_STATUSES);

  const [account, setAccount] = useState<MyAccount | null>(null);
  const [amount, setAmount] = useState("0");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [result, setResult] = useState<{
    contractNumber: string;
    maturityAt: string;
    resumed: boolean;
  } | null>(null);

  const amountValue = Number(amount);
  const minAmount = Number(product?.minSubscriptionAmount ?? 0);
  const request = { accountNumber: account?.accountNumber, subscriptionAmount: amountValue };
  const { send, onScreen, hasUnresolved } = useMoneyRequest({
    kind: "subscribe",
    productCode,
    ...request,
  });

  async function submit() {
    if (!account || submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const { response, left, resumed } = await send((config) =>
        apiClient.post<ApiResponseSubscribe>(
          `/products/${productCode}/subscriptions`,
          request,
          config,
        ),
      );
      refreshAfterTransfer(account.accountId ?? "");
      queryClient.invalidateQueries({ queryKey: ["contracts", customerId] });
      if (left) return;
      const data = response.data.data;
      setResult({
        contractNumber: data?.contractNumber ?? "",
        maturityAt: data?.maturityAt ?? "",
        resumed,
      });
    } catch (error) {
      setErrorMessage(moneyErrorMessage(error));
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  if (result) {
    return (
      <MobileScreen>
        <ScreenTitle
          className="pt-[56px]"
          description={result.resumed ? RESUMED_NOTE : undefined}
        >
          {product?.productName}
          <br />
          가입이 완료됐어요
        </ScreenTitle>
        <div className="w-full px-[24px] pb-[24px]">
          <InfoRows
            rows={[
              { label: "계약번호", value: result.contractNumber },
              { label: "가입금액", value: formatWon(amountValue) },
              {
                label: "만기일",
                value: result.maturityAt
                  ? new Date(result.maturityAt).toLocaleDateString("ko-KR")
                  : "-",
              },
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

  const cancel = () => {
    onScreen.current = false;
    router.push(`/products/${productCode}`);
  };

  if (account && product) {
    return (
      <MobileScreen>
        <MobileNavBar
          onBack={() => {
            setErrorMessage(null);
            setAccount(null);
          }}
          backDisabled={submitting}
          onCancel={cancel}
        />
        <AmountForm
          title="얼마를 가입할까요?"
          description={
            <>
              {product.productName} · {account.accountNumber}에서 출금
              <br />
              최소 가입금액 {formatWon(minAmount)}, 출금 가능금액{" "}
              {formatWon(account.availableBalance)}
            </>
          }
          amount={amount}
          onChange={setAmount}
          min={minAmount}
          limit={Number(account.availableBalance ?? 0)}
          error={errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null)}
          submitLabel="가입하기"
          submitting={submitting}
          onSubmit={submit}
        />
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} onCancel={cancel} />
      <ScreenTitle description={product ? `${product.productName}에 넣을 돈을 꺼낼 계좌예요.` : undefined}>
        어느 계좌에서 가입할까요?
      </ScreenTitle>
      <div className="flex w-full flex-col px-[24px] pb-[24px]">
        {accountsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : accountsQuery.isError ? (
          <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
        ) : isError ? (
          <ErrorText>상품을 불러오지 못했습니다.</ErrorText>
        ) : accountsQuery.data.length === 0 ? (
          <>
            <StateText>가입할 수 있는 계좌가 없습니다.</StateText>
            <AppLinkButton href="/accounts/open">계좌 개설하기</AppLinkButton>
          </>
        ) : (
          accountsQuery.data.map((a) => (
            <AccountRow key={a.accountId} account={a} onSelect={setAccount} />
          ))
        )}
      </div>
    </MobileScreen>
  );
}
