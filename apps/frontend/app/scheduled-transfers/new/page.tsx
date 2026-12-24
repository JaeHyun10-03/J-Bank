"use client";

import { useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { AccountRow } from "@/components/account-row";
import { AmountForm } from "@/components/amount-form";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { OtpForm } from "@/components/otp-form";
import { RecipientForm } from "@/components/recipient-form";
import { ScheduleForm, type Schedule } from "@/components/schedule-form";
import {
  BottomActions,
  ErrorText,
  InfoRows,
  ScreenTitle,
  StateText,
} from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { apiClient } from "@/lib/api-client";
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatWon } from "@/lib/format";
import { useIdempotencyKey, withIdempotencyKey } from "@/lib/money-request";
import { TRADABLE_STATUSES, useMyAccounts, type MyAccount } from "@/lib/my-accounts";
import { otpExpiry } from "@/lib/otp";
import {
  CLOSED_DAY_NOTICE,
  firstDueDate,
  formatDate,
  repeatLabel,
  scheduledTransfersKey,
  type ScheduledTransfer,
} from "@/lib/scheduled-transfers";
import type { components } from "@/types/api";

type ApiResponseScheduled = components["schemas"]["ApiResponseScheduledTransferResponse"];
type Step = "account" | "recipient" | "amount" | "schedule" | "confirm" | "otp" | "done";

const PREVIOUS: Partial<Record<Step, Step>> = {
  recipient: "account",
  amount: "recipient",
  schedule: "amount",
  confirm: "schedule",
};

/** 만료(AUTH_005)와 이미 취소됨(TXN_005)은 예약이 사라진 상태라 다시 등록해야 한다. */
const DISCARDED_CODES = new Set(["AUTH_005_OTP_EXPIRED", "TXN_005_TRANSACTION_NOT_PENDING"]);

/** 예약·자동이체 등록. 단계마다 주소를 두지 않아 새로고침하면 처음부터 다시 한다. */
export default function NewScheduledTransferPage() {
  const router = useRouter();
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const accountsQuery = useMyAccounts(TRADABLE_STATUSES);

  const [step, setStep] = useState<Step>("account");
  const [from, setFrom] = useState<MyAccount | null>(null);
  const [recipient, setRecipient] = useState<{
    accountNumber: string;
    recipientName: string;
  } | null>(null);
  const [amount, setAmount] = useState("0");
  const [schedule, setSchedule] = useState<Schedule | null>(null);
  const [memo, setMemo] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [pending, setPending] = useState<{ id: string; demoOtpCode: string; expiresAt: number }>();
  const [discarded, setDiscarded] = useState(false);
  // 인증이 버려진 뒤 같은 내용으로 다시 등록하면 새 요청이어야 한다. 같은 키면 취소된 예약이 돌아온다.
  const [attempt, setAttempt] = useState(0);

  const request = {
    fromAccountNumber: from?.accountNumber ?? "",
    toAccountNumber: recipient?.accountNumber ?? "",
    amount: Number(amount),
    memo: memo.trim() || undefined,
    repeatType: schedule?.repeatType ?? "ONCE",
    startDate: schedule?.startDate ?? "",
    dayOfMonth: schedule?.repeatType === "MONTHLY" ? schedule.dayOfMonth : undefined,
    endDate: schedule?.endDate || undefined,
  };
  const idempotencyKey = useIdempotencyKey({ ...request, attempt });
  const exit = () => router.push("/scheduled-transfers");

  function finish(saved: ScheduledTransfer | undefined) {
    queryClient.invalidateQueries({ queryKey: scheduledTransfersKey(customerId) });
    if (saved?.status === "PENDING_OTP" && saved.scheduledTransferId) {
      setPending({
        id: saved.scheduledTransferId,
        demoOtpCode: saved.demoOtpCode ?? "",
        expiresAt: otpExpiry(),
      });
      setDiscarded(false);
      setErrorMessage(null);
      setStep("otp");
    } else {
      setStep("done");
    }
  }

  async function register(e: React.FormEvent) {
    e.preventDefault();
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const response = await apiClient.post<ApiResponseScheduled>(
        "/scheduled-transfers",
        request,
        withIdempotencyKey(idempotencyKey),
      );
      finish(response.data.data);
    } catch (error) {
      const apiError = getApiError(error);
      setErrorMessage(
        apiError?.code
          ? resolveDomainError(apiError).message
          : "등록 결과를 확인하지 못했습니다. 다시 눌러도 같은 예약은 하나만 등록됩니다.",
      );
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  async function verify(otpCode: string) {
    setErrorMessage(null);
    try {
      const response = await apiClient.post<ApiResponseScheduled>(
        `/scheduled-transfers/${pending?.id}/otp-verifications`,
        { otpCode },
      );
      finish(response.data.data);
    } catch (error) {
      const apiError = getApiError(error);
      if (DISCARDED_CODES.has(apiError?.code ?? "")) setDiscarded(true);
      else setErrorMessage(resolveDomainError(apiError).message);
    }
  }

  const navBar = (
    <MobileNavBar
      onBack={() => {
        const previous = PREVIOUS[step];
        setErrorMessage(null);
        if (previous) setStep(previous);
        else router.back();
      }}
      onCancel={exit}
    />
  );

  if (step === "account" || !from) {
    return (
      <MobileScreen>
        {navBar}
        <ScreenTitle>어느 계좌에서 보낼까요?</ScreenTitle>
        <div className="flex w-full flex-col px-[24px] pb-[24px]">
          {accountsQuery.isPending ? (
            <StateText>불러오는 중...</StateText>
          ) : accountsQuery.isError ? (
            <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
          ) : accountsQuery.data.length === 0 ? (
            <>
              <StateText>보낼 수 있는 계좌가 없습니다.</StateText>
              <AppLinkButton href="/accounts/open">계좌 개설하기</AppLinkButton>
            </>
          ) : (
            accountsQuery.data.map((account) => (
              <AccountRow
                key={account.accountId}
                account={account}
                onSelect={(a) => {
                  setFrom(a);
                  setStep("recipient");
                }}
              />
            ))
          )}
        </div>
      </MobileScreen>
    );
  }

  if (step === "recipient" || !recipient) {
    return (
      <MobileScreen>
        {navBar}
        <RecipientForm
          fromAccountNumber={from.accountNumber ?? ""}
          initialAccountNumber={recipient?.accountNumber}
          onNext={(next) => {
            setRecipient(next);
            setStep("amount");
          }}
        />
      </MobileScreen>
    );
  }

  if (step === "amount") {
    return (
      <MobileScreen>
        {navBar}
        <AmountForm
          title="얼마를 보낼까요?"
          description={
            <>
              {recipient.recipientName}님 {recipient.accountNumber}
              <br />
              보내는 날 잔액이 모자라면 그날 안에 다시 시도해요.
            </>
          }
          amount={amount}
          onChange={setAmount}
          chips
          onSubmit={() => setStep("schedule")}
        />
      </MobileScreen>
    );
  }

  if (step === "schedule" || !schedule) {
    return (
      <MobileScreen>
        {navBar}
        <ScheduleForm
          initial={schedule}
          onNext={(next) => {
            setSchedule(next);
            setStep("confirm");
          }}
        />
      </MobileScreen>
    );
  }

  const monthly = schedule.repeatType === "MONTHLY";
  const what = `${monthly ? "매달 " : ""}${formatWon(Number(amount))}`;
  const rows = [
    { label: "받는 계좌", value: recipient.accountNumber },
    { label: "출금 계좌", value: from.accountNumber },
    { label: "반복", value: repeatLabel(schedule.repeatType, schedule.dayOfMonth) },
    {
      label: "첫 실행일",
      value: formatDate(
        firstDueDate(schedule.repeatType, schedule.startDate, schedule.dayOfMonth),
      ),
    },
    ...(monthly
      ? [{ label: "종료일", value: schedule.endDate ? formatDate(schedule.endDate) : "없음" }]
      : []),
  ];

  if (step === "otp" && pending) {
    return (
      <MobileScreen>
        {navBar}
        <ScreenTitle description="1천만 원을 넘는 이체라 한 번 더 확인할게요. 인증해야 등록돼요.">
          인증번호를 입력해주세요
        </ScreenTitle>
        <OtpForm
          key={pending.id}
          expiresAt={pending.expiresAt}
          demoOtpCode={pending.demoOtpCode}
          expired={discarded}
          error={errorMessage}
          expiredMessage="인증이 끝나 예약이 등록되지 않았어요. 다시 등록해주세요."
          restartLabel="다시 등록하기"
          onRestart={() => {
            setAttempt((n) => n + 1);
            setErrorMessage(null);
            setStep("confirm");
          }}
          onSubmit={verify}
        >
          <InfoRows
            rows={[
              { label: "받는 사람", value: recipient.recipientName },
              { label: "보낼 금액", value: what },
            ]}
          />
        </OtpForm>
      </MobileScreen>
    );
  }

  if (step === "done") {
    return (
      <MobileScreen>
        <ScreenTitle className="pt-[56px]" description={CLOSED_DAY_NOTICE}>
          {recipient.recipientName}님에게 {what}을 보내도록 등록했어요
        </ScreenTitle>
        <div className="w-full px-[24px] pb-[24px]">
          <InfoRows rows={rows} />
        </div>
        <BottomActions>
          <AppButton onClick={() => router.replace("/scheduled-transfers")}>확인</AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      {navBar}
      <ScreenTitle description={CLOSED_DAY_NOTICE}>
        {recipient.recipientName}님에게
        <br />
        {what}을 보낼까요?
      </ScreenTitle>
      <form onSubmit={register} noValidate className="flex w-full flex-1 flex-col">
        <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
          <InfoRows rows={rows} />
          <TextField
            label="받는 사람에게 보일 메모"
            placeholder="선택 입력"
            maxLength={200}
            value={memo}
            onChange={(e) => setMemo(e.target.value)}
          />
          <ErrorText>{errorMessage}</ErrorText>
        </div>
        <BottomActions>
          <AppButton type="submit" disabled={submitting}>
            등록하기
          </AppButton>
        </BottomActions>
      </form>
    </MobileScreen>
  );
}
