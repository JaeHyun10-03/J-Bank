"use client";

import { useEffect, useRef, useState } from "react";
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
import { forgetUnresolved, moneyErrorMessage, rememberUnresolved } from "@/lib/money-request";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseTransferResponse = components["schemas"]["ApiResponseTransferResponse"];

const EXPIRED = "AUTH_005_OTP_EXPIRED";
/** 이미 완료됐거나 취소된 이체. 어느 쪽인지는 이 코드만으로 알 수 없다. */
const NOT_PENDING = "TXN_005_TRANSACTION_NOT_PENDING";

export default function TransferOtpPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const refreshAfterTransfer = useRefreshAfterTransfer(useQueryClient());
  const {
    transactionId,
    otpExpiresAt,
    demoOtpCode,
    toAccountNumber,
    recipientName,
    amount,
    sent,
    sourceAccountId,
    reset,
  } = useTransferWizardStore((s) => s);

  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [ended, setEnded] = useState(false);
  // 인증 요청의 응답을 받지 못했으면 이미 보내졌을 수 있다. 그 뒤에는 취소됐다고 단정하지 않는다.
  const [uncertain, setUncertain] = useState(false);
  const [result, setResult] = useState<TransferResult | null>(null);

  // 스스로 나갈 때 입력을 비우면 아래의 "정보가 없으면 처음으로"가 뒤따라 실행돼 이동을 덮는다.
  const leavingRef = useRef(false);

  useEffect(() => {
    if (!transactionId && !result && !leavingRef.current) router.replace(`/accounts/${accountId}/transfer`);
  }, [transactionId, result, accountId, router]);

  function startOver() {
    refreshAfterTransfer(accountId);
    reset();
    router.replace(`/accounts/${accountId}/transfer`);
  }

  function checkHistory() {
    refreshAfterTransfer(sourceAccountId);
    leavingRef.current = true;
    reset();
    router.replace(`/accounts/${sourceAccountId}/transactions`);
  }

  async function handleVerify(otpCode: string) {
    const wasUncertain = uncertain;
    setErrorMessage(null);
    // 응답을 기다리는 동안 시간이 다 되거나 화면을 떠나도 결과를 모르는 이체로 다룬다.
    setUncertain(true);
    rememberUnresolved(sent);
    try {
      const response = await apiClient.post<ApiResponseTransferResponse>(
        `/transfers/${transactionId}/otp-verifications`,
        { otpCode },
      );
      forgetUnresolved(sent);
      refreshAfterTransfer(accountId);
      setResult({
        recipientName,
        toAccountNumber,
        amount,
        balanceAfter: response.data.data?.fromAccountBalanceAfter,
      });
      reset();
    } catch (error) {
      const code = getApiError(error)?.code;
      if (code && code !== NOT_PENDING && !wasUncertain) {
        setUncertain(false);
        forgetUnresolved(sent);
      }
      if (code === EXPIRED || code === NOT_PENDING) setEnded(true);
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
          leavingRef.current = true;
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
        expired={ended}
        error={errorMessage}
        expiredMessage={
          uncertain
            ? "이 이체는 이미 보내졌거나 취소됐어요. 다시 보내기 전에 거래내역에서 결과를 확인해주세요."
            : "인증이 끝나 이체가 취소됐어요. 돈은 빠져나가지 않았어요. 이체를 다시 시도해주세요."
        }
        restartLabel={uncertain ? "거래내역 확인하기" : "이체 다시 시도하기"}
        onRestart={uncertain ? checkHistory : startOver}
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
