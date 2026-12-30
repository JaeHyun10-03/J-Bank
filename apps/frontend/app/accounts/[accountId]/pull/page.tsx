"use client";

import { useRef, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { ChevronDown } from "lucide-react";
import { AccountRow } from "@/components/account-row";
import { AmountForm } from "@/components/amount-form";
import { AppButton } from "@/components/app-button";
import { BottomSheet } from "@/components/bottom-sheet";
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
  CANCELLED_TRANSFER_MESSAGE,
  moneyErrorMessage,
  rememberUnresolved,
  RESUMED_NOTE,
  UNRESOLVED_NOTICE,
  useMoneyRequest,
} from "@/lib/money-request";
import { TRADABLE_STATUSES, useMyAccounts, type MyAccount } from "@/lib/my-accounts";
import { otpExpiry } from "@/lib/otp";
import { useRefreshAfterTransfer } from "@/lib/refresh-after-transfer";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";

type ApiResponseTransferResponse = components["schemas"]["ApiResponseTransferResponse"];

/** 내 다른 계좌에서 이 계좌로 가져온다. 서버에는 방향만 다른 이체다. */
export default function PullMoneyPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const refreshAfterTransfer = useRefreshAfterTransfer(useQueryClient());
  const customerName = useAuthStore((state) => state.name);
  const { setInput, setPendingOtp } = useTransferWizardStore((s) => s);
  const accountsQuery = useMyAccounts(TRADABLE_STATUSES);

  const [view, setView] = useState<"form" | "account" | "amount">("form");
  const [sourceId, setSourceId] = useState<string | null>(null);
  const [amount, setAmount] = useState("0");
  const [draftAmount, setDraftAmount] = useState("0");
  const [submitting, setSubmitting] = useState(false);
  const submittingRef = useRef(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [result, setResult] = useState<{
    source: MyAccount;
    amount: number;
    resumed: boolean;
  } | null>(null);

  const accounts = accountsQuery.data ?? [];
  const current = accounts.find((a) => a.accountId === accountId);
  const others = accounts.filter((a) => a.accountId !== accountId);
  // 고른 뒤 잔액이 바뀌어도 새 값을 쓰도록 계좌를 복사해 두지 않고 ID로 다시 찾는다.
  const source = others.find((a) => a.accountId === sourceId);
  const available = Number(source?.availableBalance ?? 0);
  const amountValue = Number(amount);
  const request = {
    fromAccountNumber: source?.accountNumber,
    toAccountNumber: current?.accountNumber,
    amount: amountValue,
  };
  const { send, onScreen, hasUnresolved } = useMoneyRequest(request);
  // 결과를 모르는 요청이 이미 처리됐다면 잔액에서 그만큼 빠져 있다. 한도로 막으면 결과를 확인할 수 없다.
  // 처리되지 않았는데 잔액이 부족하면 서버가 거절한다.
  const overLimit = !!source && amountValue > available && !hasUnresolved;
  // 정상 계좌만 조회하므로 목록에 없으면 정지·휴면·해지 계좌 주소로 직접 들어온 것이다.
  const canSubmit = !!current && !!source && amountValue > 0 && !overLimit;

  // 떠나려 했지만 화면이 남았으면 다시 누를 수 있어야 한다.
  function release() {
    submittingRef.current = false;
    setSubmitting(false);
  }

  async function submit() {
    if (!source || !current || !canSubmit || submittingRef.current) return;
    submittingRef.current = true;
    setSubmitting(true);
    setErrorMessage(null);
    try {
      const { response, sent, left, resumed } = await send((config) =>
        apiClient.post<ApiResponseTransferResponse>("/transfers", request, config),
      );
      const data = response.data.data;
      refreshAfterTransfer(accountId);
      if (left) return release();
      if (data?.status === "PENDING_OTP" && data.transactionId) {
        setInput({
          accountId,
          fromAccountNumber: source.accountNumber ?? "",
          toAccountNumber: current.accountNumber ?? "",
          recipientName: customerName ?? "",
          amount: amountValue,
          memo: "",
        });
        setPendingOtp({
          transactionId: data.transactionId,
          otpExpiresAt: new Date(otpExpiry()).toISOString(),
          demoOtpCode: data.demoOtpCode ?? "",
          sent,
          // 돈이 나가는 쪽은 가져올 통장이다. 결과는 그 계좌의 내역에서 바로 보인다.
          sourceAccountId: source.accountId ?? accountId,
          uncertain: resumed,
        });
        // 앞서 보낸 인증이 아직 처리 중일 수 있다. 여기서 키를 잊으면 다시 보낼 때 새 이체가 된다.
        if (resumed) rememberUnresolved(sent);
        router.replace(`/accounts/${accountId}/transfer/otp`);
        return;
      }
      if (data?.status === "CANCELLED") setErrorMessage(CANCELLED_TRANSFER_MESSAGE);
      else setResult({ source, amount: amountValue, resumed });
    } catch (error) {
      setErrorMessage(moneyErrorMessage(error));
    }
    release();
  }

  if (result) {
    return (
      <MobileScreen>
        <ScreenTitle
          className="pt-[56px]"
          description={result.resumed ? RESUMED_NOTE : undefined}
        >
          가져오기 완료
        </ScreenTitle>
        <div className="w-full px-[24px] pb-[24px]">
          <InfoRows
            rows={[
              { label: "가져온 통장", value: result.source.accountNumber },
              { label: "가져온 금액", value: formatWon(result.amount) },
            ]}
          />
        </div>
        <BottomActions>
          <AppButton onClick={() => router.replace("/")}>확인</AppButton>
        </BottomActions>
      </MobileScreen>
    );
  }

  if (view === "amount") {
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => setView("form")} />
        <AmountForm
          title="가져올 금액"
          description={`${formatWon(available)}까지 가져올 수 있어요`}
          amount={draftAmount}
          onChange={setDraftAmount}
          limit={available}
          limitMessage="가져올 수 있는 금액을 초과했습니다"
          chips
          submitLabel="확인"
          onSubmit={() => {
            setAmount(draftAmount);
            setView("form");
          }}
        />
      </MobileScreen>
    );
  }

  return (
    <MobileScreen>
      <MobileNavBar
        onBack={() => {
          onScreen.current = false;
          router.back();
        }}
      />
      <ScreenTitle description={current ? `이 계좌 잔액 ${formatWon(current.balance)}` : undefined}>
        얼마를 가져올까요?
      </ScreenTitle>
      <div className="flex w-full flex-col gap-[20px] px-[24px] pb-[24px]">
        {accountsQuery.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : accountsQuery.isError ? (
          <ErrorText>계좌 목록을 불러오지 못했습니다.</ErrorText>
        ) : !current ? (
          <ErrorText>정지 또는 해지된 계좌는 거래할 수 없습니다.</ErrorText>
        ) : null}
        <PickField
          label="가져올 통장"
          value={source ? `${source.accountNumber} · ${formatWon(source.balance)}` : null}
          placeholder="계좌를 선택해주세요"
          disabled={submitting}
          onClick={() => setView("account")}
        />
        <PickField
          label="가져올 금액"
          value={amountValue > 0 ? formatWon(amountValue) : null}
          placeholder={source ? "금액을 입력해주세요" : "통장을 먼저 선택해주세요"}
          disabled={!source || submitting}
          onClick={() => {
            setDraftAmount(amount);
            setView("amount");
          }}
        />
        <ErrorText>
          {overLimit
            ? "가져올 수 있는 금액을 초과했습니다"
            : (errorMessage ?? (hasUnresolved && !submitting ? UNRESOLVED_NOTICE : null))}
        </ErrorText>
      </div>
      <BottomActions>
        <AppButton disabled={!canSubmit || submitting} onClick={submit}>
          가져오기
        </AppButton>
      </BottomActions>

      {view === "account" ? (
        <BottomSheet title="어디서 돈을 가져올까요?" onClose={() => setView("form")}>
          {others.length === 0 ? (
            <StateText>가져올 수 있는 다른 계좌가 없어요.</StateText>
          ) : (
            others.map((account) => (
              <AccountRow
                key={account.accountId}
                account={account}
                onSelect={(a) => {
                  setSourceId(a.accountId ?? null);
                  setView("form");
                }}
              />
            ))
          )}
        </BottomSheet>
      ) : null}
    </MobileScreen>
  );
}

/** 누르면 고르는 화면이 열리는 칸. 직접 입력하는 칸과 모양을 맞춘다. */
function PickField({
  label,
  value,
  placeholder,
  disabled = false,
  onClick,
}: {
  label: string;
  value: string | null;
  placeholder: string;
  disabled?: boolean;
  onClick: () => void;
}) {
  return (
    <div className="flex w-full flex-col gap-[8px]">
      <span className="text-sm font-medium text-sub" aria-hidden>
        {label}
      </span>
      <button
        type="button"
        disabled={disabled}
        onClick={onClick}
        aria-label={`${label} ${value ?? placeholder}`}
        className="flex min-h-[56px] w-full items-center justify-between gap-[12px] rounded-control border border-line bg-white px-[18px] py-[12px] text-left text-lg text-ink disabled:bg-panel"
      >
        <span className={value ? "[overflow-wrap:anywhere]" : "break-keep text-sub"}>
          {value ?? placeholder}
        </span>
        <ChevronDown className="size-[18px] shrink-0 text-sub" strokeWidth={2} aria-hidden />
      </button>
    </div>
  );
}
