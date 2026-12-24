"use client";

import { useEffect, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { OtpForm } from "@/components/otp-form";
import { InfoRows, ScreenTitle } from "@/components/screen-parts";
import { TransferCompleteCard, type TransferResult } from "@/components/transfer-complete-card";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { formatWon } from "@/lib/format";
import { moneyErrorMessage } from "@/lib/money-request";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseTransferResponse = components["schemas"]["ApiResponseTransferResponse"];

/** 만료(AUTH_005)와 이미 취소됨(TXN_005)은 묶어 둔 돈이 풀린 상태라 처음부터 다시 보내야 한다. */
const HOLD_RELEASED_CODES = new Set(["AUTH_005_OTP_EXPIRED", "TXN_005_TRANSACTION_NOT_PENDING"]);

export default function TransferOtpPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const refreshAfterTransfer = useRefreshAfterTransfer(useQueryClient());
  const { transactionId, otpExpiresAt, demoOtpCode, toAccountNumber, recipientName, amount, reset } =
    useTransferWizardStore((s) => s);

  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [released, setReleased] = useState(false);
  const [result, setResult] = useState<TransferResult | null>(null);

  useEffect(() => {
    if (!transactionId && !result) router.replace(`/accounts/${accountId}/transfer`);
  }, [transactionId, result, accountId, router]);

  function startOver() {
    refreshAfterTransfer(accountId);
    reset();
    router.replace(`/accounts/${accountId}/transfer`);
  }

  async function handleVerify(otpCode: string) {
    setErrorMessage(null);
    try {
      const response = await apiClient.post<ApiResponseTransferResponse>(
        `/transfers/${transactionId}/otp-verifications`,
        { otpCode },
      );
      refreshAfterTransfer(accountId);
      setResult({
        recipientName,
        toAccountNumber,
        amount,
        balanceAfter: response.data.data?.fromAccountBalanceAfter,
      });
      reset();
    } catch (error) {
      if (HOLD_RELEASED_CODES.has(getApiError(error)?.code ?? "")) setReleased(true);
      else setErrorMessage(moneyErrorMessage(error));
    }
  }

  if (result) {
    return (
      <TransferCompleteCard
        accountId={accountId}
        result={result}
        onConfirm={() => router.replace("/")}
      />
    );
  }

  if (!transactionId) return null;

  return (
    <MobileScreen>
      <MobileNavBar
        onBack={() => router.back()}
        onCancel={() => {
          reset();
          router.push(`/accounts/${accountId}`);
        }}
      />
      <ScreenTitle description="1천만 원을 넘는 이체라 한 번 더 확인할게요.">
        인증번호를 입력해주세요
      </ScreenTitle>
      <OtpForm
        expiresAt={new Date(otpExpiresAt).getTime()}
        demoOtpCode={demoOtpCode}
        expired={released}
        error={errorMessage}
        expiredMessage="인증이 끝나 이체가 취소됐어요. 돈은 빠져나가지 않았어요. 이체를 다시 시도해주세요."
        restartLabel="이체 다시 시도하기"
        onRestart={startOver}
        onSubmit={handleVerify}
      >
        <InfoRows
          rows={[
            { label: "받는 사람", value: recipientName },
            { label: "받는 계좌", value: toAccountNumber },
            { label: "보낼 금액", value: formatWon(amount) },
          ]}
        />
      </OtpForm>
    </MobileScreen>
  );
}
