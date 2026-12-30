"use client";

import { useRef, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQuery, useQueryClient } from "@tanstack/react-query";
import { AmountForm } from "@/components/amount-form";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, InfoRows, ScreenTitle } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { formatWon, isPositiveAmount } from "@/lib/format";
import {
  moneyErrorMessage,
  RESUMED_NOTE,
  UNRESOLVED_NOTICE,
  useMoneyRequest,
} from "@/lib/money-request";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import type { components } from "@/types/api";

type ApiResponseAccountDetailResponse = components["schemas"]["ApiResponseAccountDetailResponse"];
type ApiResponseBalanceResponse = components["schemas"]["ApiResponseBalanceResponse"];
type ApiResponseAccountTransactionResponse =
  components["schemas"]["ApiResponseAccountTransactionResponse"];

const TEXT = {
  deposit: { verb: "입금", done: "입금됐어요" },
  withdraw: { verb: "출금", done: "출금됐어요" },
} as const;

/** 입금과 출금은 부르는 API와 한도만 다르고 순서와 모양이 같다. */
export function CashPage({ kind }: { kind: keyof typeof TEXT }) {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const refreshAfterTransfer = useRefreshAfterTransfer(useQueryClient());
  const { verb, done } = TEXT[kind];

  const [step, setStep] = useState<"amount" | "confirm">("amount");
  const [amount, setAmount] = useState("0");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [result, setResult] = useState<{
    balanceAfter: number | undefined;
    resumed: boolean;
  } | null>(null);
  const amountValue = Number(amount);
  const request = { amount: amountValue, channel: "INTERNET_BANKING" };
  const { send, onScreen, hasUnresolved } = useMoneyRequest({ kind, accountId, ...request });

  const accountQuery = useQuery({
    queryKey: ["account", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseAccountDetailResponse>(
        `/accounts/${accountId}`,
      );
      return response.data.data;
    },
  });
  const balanceQuery = useQuery({
    queryKey: ["account-balance", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseBalanceResponse>(
        `/accounts/${accountId}/balance`,
      );
      return response.data.data;
    },
    enabled: kind === "withdraw",
  });
  const available = balanceQuery.data ? Number(balanceQuery.data.availableBalance ?? 0) : null;

  async function submit() {
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const { response, left, resumed } = await send((config) =>
        apiClient.post<ApiResponseAccountTransactionResponse>(
          `/accounts/${accountId}/${kind}`,
          request,
          config,
        ),
      );
      refreshAfterTransfer(accountId);
      if (left) return;
      setResult({ balanceAfter: response.data.data?.balanceAfter, resumed });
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
          description={
            <>
              {verb} 후 잔액 {formatWon(result.balanceAfter)}
              {result.resumed ? (
                <>
                  <br />
                  {RESUMED_NOTE}
                </>
              ) : null}
            </>
          }
        >
          {formatWon(amountValue)}이 {done}
        </ScreenTitle>
        <BottomActions>
          <AppButton onClick={() => router.replace(`/accounts/${accountId}`)}>확인</AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  const cancel = () => {
    onScreen.current = false;
    router.push(`/accounts/${accountId}`);
  };

  if (step === "confirm") {
    return (
      <MobileScreen>
        <MobileNavBar
          onBack={() => {
            setErrorMessage(null);
            setStep("amount");
          }}
          backDisabled={submitting}
          onCancel={cancel}
        />
        <ScreenTitle>
          {formatWon(amountValue)}을 {verb}할까요?
        </ScreenTitle>
        <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
          <InfoRows
            rows={[
              { label: `${verb} 계좌`, value: accountQuery.data?.accountNumber ?? "-" },
              { label: `${verb}액`, value: formatWon(amountValue) },
            ]}
          />
          <ErrorText>
            {errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null)}
          </ErrorText>
        </div>
        <BottomActions>
          <AppButton disabled={submitting} onClick={submit}>
            {verb}하기
          </AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} onCancel={cancel} />
      <AmountForm
        title={`얼마를 ${verb}할까요?`}
        description={
          kind === "withdraw" ? (
            <>
              출금 가능금액 {formatWon(available)}
              {isPositiveAmount(balanceQuery.data?.holdAmount) ? (
                <> (지급정지 {formatWon(balanceQuery.data?.holdAmount)} 제외)</>
              ) : null}
            </>
          ) : undefined
        }
        amount={amount}
        onChange={setAmount}
        limit={kind === "withdraw" ? available : undefined}
        error={
          kind === "withdraw" && balanceQuery.isError
            ? "잔액을 불러오지 못했습니다. 잠시 후 다시 시도해주세요."
            : null
        }
        onSubmit={() => setStep("confirm")}
      />
    </MobileScreen>
  );
}
