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
import {
  forgetUnresolved,
  isOutcomeUnknown,
  rememberUnresolved,
  RESUMED_NOTE,
  UNRESOLVED_NOTICE,
  useMoneyRequest,
  type SentRequest,
} from "@/lib/money-request";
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

const EXPIRED = "AUTH_005_OTP_EXPIRED";
const INTERNAL_ERROR = "COMMON_006_INTERNAL_ERROR";
/** 이미 시작됐거나 취소된 예약. 어느 쪽인지는 예약을 조회해야 안다. */
const NOT_PENDING = "TXN_005_TRANSACTION_NOT_PENDING";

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
  const [sentMemo, setSentMemo] = useState("");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [pending, setPending] = useState<{
    id: string;
    demoOtpCode: string;
    expiresAt: number;
    sent: SentRequest;
  }>();
  const [ended, setEnded] = useState(false);
  // 인증 요청의 응답을 받지 못했으면 이미 시작됐을 수 있다. 확인하기 전에는 다시 등록하게 하지 않는다.
  const [uncertain, setUncertain] = useState(false);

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
  const { send, onScreen, hasUnresolved } = useMoneyRequest(request);
  const [resumed, setResumed] = useState(false);
  // 메모가 바뀌면 새 예약이 된다. 결과를 모르는 등록의 메모는 그 결과를 받을 때까지 바꾸지 못하게 한다.
  // 입력하는 도중에 앞 등록의 메모와 같아졌다고 잠그지 않게, 처음이나 보낸 때 그대로인지도 본다.
  const memoLocked = submitting || (hasUnresolved && memo === sentMemo);
  const exit = () => {
    onScreen.current = false;
    router.push("/scheduled-transfers");
  };

  function refreshList() {
    queryClient.invalidateQueries({ queryKey: scheduledTransfersKey(customerId) });
  }

  function finish(saved: ScheduledTransfer | undefined, sent: SentRequest, wasResumed = false) {
    refreshList();
    if (saved?.status === "PENDING_OTP" && saved.scheduledTransferId) {
      setPending({
        id: saved.scheduledTransferId,
        demoOtpCode: saved.demoOtpCode ?? "",
        expiresAt: otpExpiry(),
        sent,
      });
      setEnded(false);
      // 이어 간 등록이면 앞서 보낸 인증이 아직 처리 중일 수 있다. 키를 잊으면 다시 등록할 때 새 예약이 된다.
      setUncertain(wasResumed);
      if (wasResumed) rememberUnresolved(sent);
      setErrorMessage(null);
      setStep("otp");
    } else if (saved?.status === "CANCELLED") {
      // 끊긴 요청을 이어 갔는데 그사이 인증 시간이 지난 경우다. 등록된 것으로 보이면 안 된다.
      setErrorMessage("앞서 요청한 예약은 취소됐어요. 다시 누르면 새로 등록해요.");
    } else {
      setStep("done");
    }
  }

  async function register(e: React.FormEvent) {
    e.preventDefault();
    if (submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setSentMemo(memo);
    setErrorMessage(null);
    try {
      const { response, sent, left, resumed: wasResumed } = await send((config) =>
        apiClient.post<ApiResponseScheduled>("/scheduled-transfers", request, config),
      );
      if (left) {
        refreshList();
        return;
      }
      setResumed(wasResumed);
      finish(response.data.data, sent, wasResumed);
    } catch (error) {
      const apiError = getApiError(error);
      setErrorMessage(
        apiError?.code && apiError.code !== INTERNAL_ERROR
          ? resolveDomainError(apiError).message
          : "등록 결과를 확인하지 못했습니다. 다시 눌러도 같은 예약은 하나만 등록됩니다.",
      );
    } finally {
      submittingRef.current = false;
      setSubmitting(false);
    }
  }

  async function verify(otpCode: string) {
    if (!pending) return;
    const { id, sent } = pending;
    const wasUncertain = uncertain;
    onScreen.current = true;
    setErrorMessage(null);
    // 응답을 기다리는 동안 시간이 다 되거나 화면을 떠나도 결과를 모르는 예약으로 다룬다.
    setUncertain(true);
    rememberUnresolved(sent);
    try {
      const response = await apiClient.post<ApiResponseScheduled>(
        `/scheduled-transfers/${id}/otp-verifications`,
        { otpCode },
      );
      // 떠난 뒤에 온 결과는 고객이 보지 못했으므로 키를 남긴다.
      if (!onScreen.current) {
        refreshList();
        return;
      }
      forgetUnresolved(sent);
      finish(response.data.data, sent);
    } catch (error) {
      if (!onScreen.current) return;
      const apiError = getApiError(error);
      if (!apiError?.code || apiError.code === INTERNAL_ERROR) {
        setErrorMessage("인증 결과를 확인하지 못했습니다. 인증번호를 다시 입력해주세요.");
        return;
      }
      if (apiError.code === NOT_PENDING || (apiError.code === EXPIRED && wasUncertain)) {
        await checkSaved(id, sent);
        return;
      }
      if (!isOutcomeUnknown(error) && !wasUncertain) {
        setUncertain(false);
        forgetUnresolved(sent);
      }
      if (apiError.code === EXPIRED) setEnded(true);
      else setErrorMessage(resolveDomainError(apiError).message);
    }
  }

  /** 예약이 시작됐는지 취소됐는지 서버에 묻는다. 그래도 모르면 예약 목록에서 확인하게 한다. */
  async function checkSaved(id: string, sent: SentRequest) {
    try {
      const response = await apiClient.get<ApiResponseScheduled>(`/scheduled-transfers/${id}`);
      if (!onScreen.current) return;
      const saved = response.data.data;
      if (saved?.status === "ACTIVE" || saved?.status === "COMPLETED") {
        forgetUnresolved(sent);
        finish(saved, sent);
        return;
      }
      if (saved?.status === "CANCELLED") {
        forgetUnresolved(sent);
        setUncertain(false);
      }
    } catch {
      // 조회도 실패하면 결과를 모르는 채로 둔다.
    }
    setEnded(true);
  }

  const navBar = (
    <MobileNavBar
      onBack={() => {
        const previous = PREVIOUS[step];
        setErrorMessage(null);
        if (previous) setStep(previous);
        else {
          onScreen.current = false;
          router.back();
        }
      }}
      backDisabled={submitting}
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
          expired={ended}
          error={errorMessage}
          expiredMessage={
            uncertain
              ? "등록됐는지 확인하지 못했어요. 다시 등록하기 전에 예약 목록을 확인해주세요."
              : "인증이 끝나 예약이 등록되지 않았어요. 다시 등록해주세요."
          }
          restartLabel={uncertain ? "예약 목록 보기" : "다시 등록하기"}
          onRestart={() => {
            if (uncertain) {
              refreshList();
              exit();
              return;
            }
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
        <ScreenTitle
          className="pt-[56px]"
          description={
            <>
              {CLOSED_DAY_NOTICE}
              {resumed ? (
                <>
                  <br />
                  {RESUMED_NOTE}
                </>
              ) : null}
            </>
          }
        >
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
            disabled={memoLocked}
            onChange={(e) => setMemo(e.target.value)}
          />
          <ErrorText>
            {errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null)}
          </ErrorText>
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
