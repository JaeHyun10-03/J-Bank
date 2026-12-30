"use client";

import { useEffect, useRef, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { AppButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, InfoRows, ScreenTitle } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { TransferCompleteCard, type TransferResult } from "@/components/transfer-complete-card";
import { apiClient } from "@/lib/api-client";
import { formatWon } from "@/lib/format";
import {
  CANCELLED_TRANSFER_MESSAGE,
  moneyErrorMessage,
  rememberUnresolved,
  UNRESOLVED_NOTICE,
  useMoneyRequest,
} from "@/lib/money-request";
import { otpExpiry } from "@/lib/otp";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseTransferResponse = components["schemas"]["ApiResponseTransferResponse"];

const MEMO_LENGTH = 200;

export default function TransferConfirmPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const refreshAfterTransfer = useRefreshAfterTransfer(useQueryClient());
  const wizard = useTransferWizardStore((s) => s);
  const { fromAccountNumber, toAccountNumber, recipientName, amount } = wizard;

  const [memo, setMemo] = useState(wizard.memo);
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [result, setResult] = useState<TransferResult | null>(null);

  const request = {
    fromAccountNumber,
    toAccountNumber,
    amount,
    memo: memo.trim() || undefined,
  };
  const { send, onScreen, hasUnresolved } = useMoneyRequest(request);

  // 메모가 바뀌면 새 이체가 된다. 결과를 모르는 요청의 메모는 그 결과를 받을 때까지 바꾸지 못하게 한다.
  // 입력하는 도중에 앞 요청의 메모와 같아졌다고 잠그지 않게, 들어온 때나 보낸 때 그대로인지도 본다.
  const memoLocked = submitting || (hasUnresolved && memo === wizard.memo);

  useEffect(() => {
    // 스스로 나가며 입력을 비웠을 때는 그 이동을 덮지 않는다.
    if (!toAccountNumber && !result && onScreen.current) router.replace(`/accounts/${accountId}/transfer`);
  }, [toAccountNumber, result, accountId, router, onScreen]);

  // 떠나려 했지만 화면이 남았으면 다시 누를 수 있어야 한다.
  function release() {
    submittingRef.current = false;
    setSubmitting(false);
  }

  async function handleSend(e: React.FormEvent) {
    e.preventDefault();
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    // 메모까지 같아야 같은 이체다. 뒤로 갔다 와도 같은 내용으로 이어지게 보낸 메모를 남긴다.
    useTransferWizardStore.setState({ memo });
    try {
      const { response, sent, left, resumed } = await send((config) =>
        apiClient.post<ApiResponseTransferResponse>("/transfers", request, config),
      );
      const data = response.data.data;
      refreshAfterTransfer(accountId);
      if (left) return release();
      if (data?.status === "PENDING_OTP" && data.transactionId) {
        wizard.setPendingOtp({
          transactionId: data.transactionId,
          otpExpiresAt: new Date(otpExpiry()).toISOString(),
          // 없을 때도 빈 값으로 덮어써 앞선 이체의 번호가 남지 않게 한다.
          demoOtpCode: data.demoOtpCode ?? "",
          sent,
          sourceAccountId: accountId,
          uncertain: resumed,
        });
        // 앞서 보낸 인증이 아직 처리 중일 수 있다. 여기서 키를 잊으면 다시 보낼 때 새 이체가 된다.
        if (resumed) rememberUnresolved(sent);
        // 뒤로 가서 같은 이체를 다시 보내지 않게 확인 화면을 기록에서 뺀다.
        router.replace(`/accounts/${accountId}/transfer/otp`);
        return;
      }
      if (data?.status === "CANCELLED") {
        // 끊긴 고액 이체를 이어 갔는데 그사이 인증 시간이 지난 경우다. 보낸 것으로 보이면 안 된다.
        setErrorMessage(CANCELLED_TRANSFER_MESSAGE);
      } else {
        setResult({
          recipientName,
          toAccountNumber,
          amount,
          balanceAfter: data?.fromAccountBalanceAfter,
          resumed,
        });
        wizard.reset();
      }
    } catch (error) {
      setErrorMessage(moneyErrorMessage(error));
    }
    release();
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

  if (!toAccountNumber) return null;

  return (
    <MobileScreen>
      <MobileNavBar
        onBack={() => {
          onScreen.current = false;
          useTransferWizardStore.setState({ memo });
          router.back();
        }}
        onCancel={() => {
          onScreen.current = false;
          wizard.reset();
          router.push(`/accounts/${accountId}`);
        }}
      />
      <ScreenTitle>
        {recipientName}님에게
        <br />
        {formatWon(amount)}을 보낼까요?
      </ScreenTitle>
      <form onSubmit={handleSend} noValidate className="flex w-full flex-1 flex-col">
        <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
          <InfoRows
            rows={[
              { label: "받는 계좌", value: toAccountNumber },
              { label: "출금 계좌", value: fromAccountNumber },
            ]}
          />
          <TextField
            label="받는 사람에게 보일 메모"
            placeholder="선택 입력"
            maxLength={MEMO_LENGTH}
            value={memo}
            disabled={memoLocked}
            onChange={(e) => setMemo(e.target.value)}
          />
          <ErrorText>
            {errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null)}
          </ErrorText>
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={submitting}>
            보내기
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
