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
import {
  forgetUnresolved,
  isOutcomeUnknown,
  moneyErrorMessage,
  rememberUnresolved,
  useOnScreen,
} from "@/lib/money-request";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import { isPull, useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseTransferResponse = components["schemas"]["ApiResponseTransferResponse"];

const EXPIRED = "AUTH_005_OTP_EXPIRED";
/** 이미 완료됐거나 취소된 이체. 어느 쪽인지는 이 코드만으로 알 수 없다. */
const NOT_PENDING = "TXN_005_TRANSACTION_NOT_PENDING";

/**
 * 인증을 기다리는 사이 계좌가 정지·휴면이 돼 서버가 취소한 이체. 이미 보내진 이체에는 오지 않는 코드라,
 * 앞 요청의 결과를 몰랐더라도 취소됐다고 말할 수 있다.
 */
const CANCELLED: Record<string, string> = {
  ACC_009_ACCOUNT_STATUS_INVALID:
    "보내는 계좌를 지금 쓸 수 없어 이체가 취소됐어요. 돈은 빠져나가지 않았어요.",
  // 받는 사람의 계좌 상태는 남의 정보라 이유를 알리지 않는다.
  TXN_004_COUNTERPARTY_ACCOUNT_INVALID:
    "받는 계좌로 지금 보낼 수 없어 이체가 취소됐어요. 돈은 빠져나가지 않았어요.",
};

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
    uncertain,
    reset,
  } = useTransferWizardStore((s) => s);

  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [ended, setEnded] = useState(false);
  const [cancelledMessage, setCancelledMessage] = useState<string | null>(null);
  const [result, setResult] = useState<TransferResult | null>(null);

  const onScreen = useOnScreen();

  useEffect(() => {
    // 스스로 나가며 입력을 비웠을 때는 그 이동을 덮지 않는다.
    if (!transactionId && !result && onScreen.current) {
      router.replace(`/accounts/${accountId}/transfer`);
    }
  }, [transactionId, result, accountId, router, onScreen]);

  function startOver() {
    refreshAfterTransfer(accountId);
    onScreen.current = false;
    reset();
    const from = isPull({ sourceAccountId }, accountId) ? "pull" : "transfer";
    router.replace(`/accounts/${accountId}/${from}`);
  }

  function checkHistory() {
    refreshAfterTransfer(sourceAccountId);
    onScreen.current = false;
    reset();
    router.replace(`/accounts/${sourceAccountId}/transactions`);
  }

  // 인증 요청의 응답을 받지 못했으면 이미 보내졌을 수 있다. 그 뒤에는 취소됐다고 단정하지 않는다.
  const setUncertain = (value: boolean) => useTransferWizardStore.setState({ uncertain: value });

  async function handleVerify(otpCode: string) {
    const wasUncertain = uncertain;
    onScreen.current = true;
    setErrorMessage(null);
    // 응답을 기다리는 동안 시간이 다 되거나 화면을 떠나도 결과를 모르는 이체로 다룬다.
    setUncertain(true);
    rememberUnresolved(sent);
    try {
      const response = await apiClient.post<ApiResponseTransferResponse>(
        `/transfers/${transactionId}/otp-verifications`,
        { otpCode },
      );
      refreshAfterTransfer(accountId);
      // 떠난 뒤에 온 결과는 고객이 보지 못했다. 키를 남기고, 새로 입력 중인 이체도 건드리지 않는다.
      if (!onScreen.current) return;
      forgetUnresolved(sent);
      setResult({
        recipientName,
        toAccountNumber,
        amount,
        balanceAfter: response.data.data?.fromAccountBalanceAfter,
      });
      reset();
    } catch (error) {
      if (!onScreen.current) return;
      const code = getApiError(error)?.code;
      const cancelled = code ? CANCELLED[code] : undefined;
      if (cancelled) {
        setUncertain(false);
        forgetUnresolved(sent);
        refreshAfterTransfer(accountId);
        setCancelledMessage(cancelled);
        setEnded(true);
        return;
      }
      if (!isOutcomeUnknown(error) && code !== NOT_PENDING && !wasUncertain) {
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
        onBack={() => {
          onScreen.current = false;
          router.back();
        }}
        onCancel={() => {
          onScreen.current = false;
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
          cancelledMessage ??
          (uncertain
            ? "이 이체는 이미 보내졌거나 취소됐어요. 다시 보내기 전에 거래내역에서 결과를 확인해주세요."
            : "인증이 끝나 이체가 취소됐어요. 돈은 빠져나가지 않았어요. 이체를 다시 시도해주세요.")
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
