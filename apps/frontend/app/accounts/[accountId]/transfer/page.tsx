"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { AmountForm } from "@/components/amount-form";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { RecipientForm } from "@/components/recipient-form";
import { ErrorText, StateText } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { formatWon } from "@/lib/format";
import { isPull, useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseAccountDetailResponse = components["schemas"]["ApiResponseAccountDetailResponse"];
type ApiResponseBalanceResponse = components["schemas"]["ApiResponseBalanceResponse"];

export default function TransferInputPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const { setInput, reset } = useTransferWizardStore((s) => s);
  // 확인 화면에서 뒤로 왔을 때만 앞 입력을 되살린다. 가져오기의 값은 받는 사람이 이 계좌라 쓰지 않는다.
  const [saved] = useState(() => {
    const state = useTransferWizardStore.getState();
    const mine = state.accountId === accountId && !isPull(state, accountId);
    return mine && state.toAccountNumber ? state : null;
  });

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
  });

  const [recipient, setRecipient] = useState(
    saved ? { accountNumber: saved.toAccountNumber, recipientName: saved.recipientName } : null,
  );
  const [step, setStep] = useState<"recipient" | "amount">(saved ? "amount" : "recipient");
  const [amount, setAmount] = useState(saved ? String(saved.amount) : "0");

  const fromAccountNumber = accountQuery.data?.accountNumber ?? "";
  const available = balanceQuery.data ? Number(balanceQuery.data.availableBalance ?? 0) : null;

  function cancel() {
    reset();
    router.push(`/accounts/${accountId}`);
  }

  if (accountQuery.isError || balanceQuery.isError) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => router.back()} />
        <ErrorText className="px-[24px] py-[24px]">
          계좌 정보를 불러오지 못했습니다. 잠시 후 다시 시도해주세요.
        </ErrorText>
      </MobileScreen>
    );
  }
  // 출금 계좌를 모르면 같은 계좌로 보내는 것을 막을 수 없으므로 기다린다.
  if (!fromAccountNumber) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => router.back()} />
        <StateText>불러오는 중...</StateText>
      </MobileScreen>
    );
  }

  if (step === "amount" && recipient) {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => setStep("recipient")} onCancel={cancel} />
        <AmountForm
          title="얼마를 보낼까요?"
          description={
            <>
              {recipient.recipientName}님 {recipient.accountNumber}
              <br />
              출금 가능금액 {formatWon(available)}
            </>
          }
          amount={amount}
          onChange={setAmount}
          limit={available}
          chips
          onSubmit={() => {
            setInput({
              accountId,
              fromAccountNumber,
              toAccountNumber: recipient.accountNumber,
              recipientName: recipient.recipientName,
              amount: Number(amount),
              memo: saved?.memo ?? "",
            });
            router.push(`/accounts/${accountId}/transfer/confirm`);
          }}
        />
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar
        onBack={() => {
          reset();
          router.back();
        }}
        onCancel={cancel}
      />
      <RecipientForm
        fromAccountNumber={fromAccountNumber}
        initialAccountNumber={recipient?.accountNumber}
        onNext={(next) => {
          setRecipient(next);
          setStep("amount");
        }}
      />
    </MobileScreen>
  );
}
