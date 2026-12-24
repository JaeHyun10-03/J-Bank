"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import { Star, Landmark } from "lucide-react";
import { apiClient } from "@/lib/api-client";
import {
  appendAmountDigit,
  removeLastAmountDigit,
  formatWon,
  formatAccountNumber,
} from "@/lib/format";
import { useAuthStore } from "@/lib/auth-store";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";
import type { components } from "@/types/api";
import { MobileScreen } from "@/components/mobile-screen";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { AmountKeypad } from "@/components/amount-keypad";

type ApiResponsePage =
  components["schemas"]["ApiResponsePageResponseCustomerAccountSummaryResponse"];
type ApiResponseAccountDetailResponse = components["schemas"]["ApiResponseAccountDetailResponse"];
type ApiResponseBalanceResponse = components["schemas"]["ApiResponseBalanceResponse"];
type Account = components["schemas"]["CustomerAccountSummaryResponse"];

const ACCOUNT_NUMBER_PATTERN = /^\d{3}-\d{6}-\d$/;
const CHIPS = [
  { label: "+1만", delta: 10_000 },
  { label: "+10만", delta: 100_000 },
  { label: "+100만", delta: 1_000_000 },
];

type AccountStep = "account" | "amount";

export default function TransferInputPage() {
  const { accountId } = useParams<{ accountId: string }>();
  const router = useRouter();
  const customerId = useAuthStore((state) => state.customerId);
  const setInput = useTransferWizardStore((s) => s.setInput);

  const accountQuery = useQuery({
    queryKey: ["account", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseAccountDetailResponse>(`/accounts/${accountId}`);
      return response.data.data;
    },
  });
  const balanceQuery = useQuery({
    queryKey: ["account-balance", accountId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseBalanceResponse>(`/accounts/${accountId}/balance`);
      return response.data.data;
    },
  });
  const accountsQuery = useQuery({
    queryKey: ["accounts", customerId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponsePage>(`/customers/${customerId}/accounts`, {
        params: { page: 0, size: 20 },
      });
      return response.data.data?.content ?? [];
    },
    enabled: !!customerId,
  });

  const [accountStep, setAccountStep] = useState<AccountStep>("account");
  const [accountDigits, setAccountDigits] = useState("");
  const [accountError, setAccountError] = useState<string | null>(null);
  const [amount, setAmount] = useState("0");

  const toAccountNumber = formatAccountNumber(accountDigits);
  const accountValid = ACCOUNT_NUMBER_PATTERN.test(toAccountNumber);
  const amountValue = Number(amount);
  const availableBalance = Number(balanceQuery.data?.availableBalance ?? 0);

  function selectMyAccount(account: Account) {
    setAccountDigits((account.accountNumber ?? "").replace(/\D/g, ""));
    setAccountError(null);
    setAccountStep("amount");
  }

  function goToAmountStep() {
    if (!accountValid) return;
    if (toAccountNumber === accountQuery.data?.accountNumber) {
      setAccountError("출금 계좌와 동일한 계좌로는 이체할 수 없습니다.");
      return;
    }
    setAccountError(null);
    setAccountStep("amount");
  }

  function submitTransferInput() {
    setInput({
      fromAccountNumber: accountQuery.data?.accountNumber ?? "",
      toAccountNumber,
      amount: amountValue,
      memo: "",
    });
    router.push(`/accounts/${accountId}/transfer/confirm`);
  }

  if (accountStep === "amount") {
    return (
      <MobileScreen className="items-start animate-in slide-in-from-right fade-in duration-250">
        <MobileNavBar
          onBack={() => setAccountStep("account")}
          onCancel={() => router.push(`/accounts/${accountId}`)}
        />
        <div className="flex w-full flex-col gap-[8px] px-[24px] pt-[16px]">
          <div className="flex items-center gap-[8px]">
            <span className="size-[22px] rounded-full bg-[#4262ff]" />
            <p className="text-[15px] font-semibold text-[#191f28]">
              {accountQuery.data?.accountNumber} 에서
            </p>
          </div>
          <div className="flex items-center gap-[8px]">
            <span className="size-[22px] rounded-full bg-[#f5c842]" />
            <p className="text-[15px] font-semibold text-[#191f28]">{toAccountNumber} 로</p>
          </div>
        </div>
        <div className="flex w-full flex-col gap-[8px] px-[24px] pb-[8px] pt-[16px]">
          <p className="text-[24px] font-bold text-[#8b95a1]">얼마를 보내시겠어요?</p>
          <p className="text-[14px]">
            <span className="text-[#8b95a1]">출금 가능금액 </span>
            <span className="font-semibold text-[#6b7684]">{formatWon(availableBalance)}</span>
          </p>
        </div>
        <div className="flex h-[86px] items-center px-[24px]">
          <p className="text-[30px] font-bold text-[#191f28]">{formatWon(amountValue)}</p>
        </div>
        <div className="min-h-px flex-1" />
        <div className="flex w-full gap-[8px] px-[24px] pb-[16px]">
          {CHIPS.map((chip) => (
            <button
              key={chip.label}
              type="button"
              onClick={() => setAmount(String(Math.min(amountValue + chip.delta, availableBalance)))}
              className="flex-1 rounded-[10px] bg-[#edf1f7] py-[12px]"
            >
              <p className="whitespace-nowrap text-[14px] font-semibold text-[#4262ff]">{chip.label}</p>
            </button>
          ))}
          <button
            type="button"
            onClick={() => setAmount(String(availableBalance))}
            className="flex-1 rounded-[10px] bg-[#edf1f7] py-[12px]"
          >
            <p className="whitespace-nowrap text-[14px] font-semibold text-[#4262ff]">전액</p>
          </button>
        </div>
        <AmountKeypad
          onDigit={(d) => setAmount((cur) => appendAmountDigit(cur, d))}
          onBackspace={() => setAmount((cur) => removeLastAmountDigit(cur))}
        />
        <div className="w-full px-[16px] pb-[16px] pt-[8px]">
          <button
            type="button"
            disabled={amountValue <= 0 || amountValue > availableBalance}
            onClick={submitTransferInput}
            className={
              amountValue > 0 && amountValue <= availableBalance
                ? "w-full rounded-[14px] bg-[#0114a7] py-[17px] text-[17px] font-semibold text-white"
                : "w-full rounded-[14px] bg-[#f2f4f6] py-[17px] text-[17px] font-semibold text-[#b0b8c1]"
            }
          >
            다음
          </button>
        </div>
      </MobileScreen>
    );
  }

  return (
    <MobileScreen className="items-start animate-in slide-in-from-right fade-in duration-250">
      <MobileNavBar onBack={() => router.back()} onCancel={() => router.push(`/accounts/${accountId}`)} />
      <div className="flex w-full flex-col px-[24px] pb-[24px] pt-[16px]">
        <p className="text-[24px] font-bold leading-[30px] text-[#191f28]">어디로 돈을 보낼까요?</p>
      </div>

      <div className="flex w-full px-[24px] pb-[32px]">
        <input
          autoFocus
          inputMode="numeric"
          value={accountDigits ? toAccountNumber : ""}
          onChange={(e) => setAccountDigits(e.target.value.replace(/\D/g, "").slice(0, 10))}
          onKeyDown={(e) => e.key === "Enter" && goToAmountStep()}
          placeholder="계좌번호 입력"
          className="w-full rounded-[14px] border border-[#e0e6f1] p-[20px] text-[16px] text-[#191f28] placeholder:text-[#b0b8c4] focus:outline-none"
        />
      </div>
      {accountError ? (
        <p className="w-full px-[24px] pb-[12px] text-[13px] text-[#f04452]">{accountError}</p>
      ) : null}

      <div className="w-full px-[24px] pb-[12px]">
        <p className="text-[15px] font-bold text-[#191f28]">내 계좌</p>
      </div>
      {(accountsQuery.data ?? [])
        .filter((a) => a.accountId !== accountId)
        .map((account) => (
          <button
            key={account.accountId}
            type="button"
            onClick={() => selectMyAccount(account)}
            className="flex w-full items-center gap-[12px] px-[24px] py-[8px]"
          >
            <div className="flex size-[40px] items-center justify-center rounded-full bg-[#3350f5]">
              <Landmark className="size-[18px] text-white" strokeWidth={1.8} />
            </div>
            <div className="flex flex-1 flex-col items-start gap-[1px]">
              <p className="text-[16px] font-semibold text-[#191f28]">입출금통장</p>
              <p className="text-[13px] text-[#8b95a5]">{account.accountNumber}</p>
            </div>
            <Star className="size-[22px] text-[#e0e6f1]" strokeWidth={1.8} />
          </button>
        ))}

      <div className="flex w-full justify-center pt-[24px]">
        <div className="flex items-center gap-[6px] rounded-full bg-white px-[16px] py-[12px] shadow-[0px_2px_8px_0px_rgba(0,0,0,0.08)]">
          <span className="size-[16px] rounded-full bg-[#4262ff]" />
          <p className="text-[14px] font-semibold text-[#191f28]">한 글자만 쳐도 찾아줘요</p>
        </div>
      </div>

      <div className="min-h-px flex-1" />
      {accountValid ? (
        <div className="w-full px-[16px] pb-[16px] pt-[8px]">
          <button
            type="button"
            onClick={goToAmountStep}
            className="w-full rounded-[14px] bg-[#0114a7] py-[16px] text-[17px] font-semibold text-white"
          >
            다음
          </button>
        </div>
      ) : null}
    </MobileScreen>
  );
}
