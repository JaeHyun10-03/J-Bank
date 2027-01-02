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
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatWon } from "@/lib/format";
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
  const [result, setResult] = useState<{ contractNumber: string; maturityAt: string } | null>(null);

  const amountValue = Number(amount);
  const minAmount = Number(product?.minSubscriptionAmount ?? 0);

  async function submit() {
    if (!account || submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const response = await apiClient.post<ApiResponseSubscribe>(
        `/products/${productCode}/subscriptions`,
        { accountNumber: account.accountNumber, subscriptionAmount: amountValue },
      );
      const data = response.data.data;
      refreshAfterTransfer(account.accountId ?? "");
      queryClient.invalidateQueries({ queryKey: ["contracts", customerId] });
      setResult({
        contractNumber: data?.contractNumber ?? "",
        maturityAt: data?.maturityAt ?? "",
      });
    } catch (error) {
      const apiError = getApiError(error);
      setErrorMessage(
        apiError?.code
          ? resolveDomainError(apiError).message
          : // 가입 API는 멱등키를 받지 않는다. 다시 누르면 두 번 가입될 수 있어 먼저 확인하게 한다.
            "처리 결과를 확인하지 못했습니다. 다시 누르기 전에 내 가입상품을 확인해주세요.",
      );
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  if (result) {
    return (
      <MobileScreen>
        <ScreenTitle className="pt-[56px]">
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

  const cancel = () => router.push(`/products/${productCode}`);

  if (account && product) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => setAccount(null)} onCancel={cancel} />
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
          error={errorMessage}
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
