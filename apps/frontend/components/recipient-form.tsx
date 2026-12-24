"use client";

import { useState } from "react";
import { UserRound } from "lucide-react";
import { AccountRow } from "@/components/account-row";
import { AppButton } from "@/components/app-button";
import { BottomActions, ErrorText, ScreenTitle } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { getApiError } from "@/lib/api-error";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatAccountNumber } from "@/lib/format";
import { TRADABLE_STATUSES, useMyAccounts } from "@/lib/my-accounts";
import { useRecentRecipients, useRecipient } from "@/lib/recipients";

/** 번호를 고쳐야 하는 거절. 다시 조회해도 결과가 같으므로 다시 시도 버튼을 두지 않는다. */
const WRONG_ACCOUNT_CODES = new Set([
  "TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND",
  "TXN_004_COUNTERPARTY_ACCOUNT_INVALID",
  "COMMON_001_VALIDATION_FAILED",
]);

/**
 * 받는 계좌를 정하는 단계. 송금과 예약이체 등록이 함께 쓴다.
 * 예금주 이름을 확인해야만 다음으로 넘어갈 수 있다.
 */
export function RecipientForm({
  fromAccountNumber,
  initialAccountNumber = "",
  onNext,
}: {
  fromAccountNumber: string;
  initialAccountNumber?: string;
  onNext: (recipient: { accountNumber: string; recipientName: string }) => void;
}) {
  const [digits, setDigits] = useState(initialAccountNumber.replace(/\D/g, ""));
  const accountNumber = formatAccountNumber(digits);
  const complete = digits.length === 10;
  const sameAccount = complete && accountNumber === fromAccountNumber;

  const recipientQuery = useRecipient(sameAccount ? "" : accountNumber);
  const recentQuery = useRecentRecipients();
  const accountsQuery = useMyAccounts(TRADABLE_STATUSES);
  const others = (accountsQuery.data ?? []).filter((a) => a.accountNumber !== fromAccountNumber);
  const recents = recentQuery.data ?? [];

  const recipientName = recipientQuery.data?.recipientName;
  const ready = complete && !sameAccount && !!recipientName && !recipientQuery.isFetching;

  const lookupError = recipientQuery.isError ? getApiError(recipientQuery.error) : undefined;
  const retryable =
    recipientQuery.isError && !recipientQuery.isFetching && !WRONG_ACCOUNT_CODES.has(lookupError?.code ?? "");
  const errorMessage = sameAccount
    ? "출금 계좌와 동일한 계좌로는 이체할 수 없습니다."
    : recipientQuery.isError && !recipientQuery.isFetching
      ? resolveDomainError(lookupError).message
      : null;

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!ready) return;
    onNext({ accountNumber, recipientName });
  }

  function choose(chosen: string | undefined) {
    setDigits((chosen ?? "").replace(/\D/g, ""));
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="flex w-full flex-1 flex-col">
      <ScreenTitle>어디로 보낼까요?</ScreenTitle>
      <div className="flex w-full flex-col gap-[12px] px-[24px] pb-[24px]">
        <TextField
          label="받는 계좌번호"
          autoFocus
          inputMode="numeric"
          autoComplete="off"
          placeholder="숫자 10자리"
          value={accountNumber}
          onChange={(e) => setDigits(e.target.value.replace(/\D/g, "").slice(0, 10))}
        />
        <div role="status" className="w-full">
          {recipientQuery.isFetching ? (
            <p className="text-base text-sub">예금주를 확인하고 있어요...</p>
          ) : ready ? (
            <p className="w-full rounded-control bg-point-soft px-[20px] py-[14px] text-base text-sub">
              예금주 <span className="font-semibold text-ink [overflow-wrap:anywhere]">{recipientName}</span>
            </p>
          ) : null}
        </div>
        <ErrorText>{errorMessage}</ErrorText>
        {retryable ? (
          <button
            type="button"
            onClick={() => recipientQuery.refetch()}
            className="min-h-[44px] self-start rounded-control text-base font-semibold text-point"
          >
            예금주 다시 확인하기
          </button>
        ) : null}
      </div>

      {recents.length > 0 ? (
        <section className="w-full px-[24px] pb-[20px]">
          <h2 className="pb-[4px] text-base font-bold text-ink">최근 보낸 계좌</h2>
          {recents.map((recent) => (
            <button
              key={recent.accountNumber}
              type="button"
              aria-label={`최근 보낸 계좌 ${recent.recipientName} ${recent.accountNumber}`}
              onClick={() => choose(recent.accountNumber)}
              className="flex min-h-[64px] w-full items-center gap-[14px] rounded-control py-[8px] text-left"
            >
              <span className="flex size-[40px] shrink-0 items-center justify-center rounded-full bg-page">
                <UserRound className="size-[18px] text-sub" strokeWidth={1.8} aria-hidden />
              </span>
              <span className="flex min-w-0 flex-1 flex-col">
                <span className="text-base font-semibold text-ink [overflow-wrap:anywhere]">
                  {recent.recipientName}
                </span>
                <span className="text-sm text-sub">{recent.accountNumber}</span>
              </span>
            </button>
          ))}
        </section>
      ) : null}

      {others.length > 0 ? (
        <section className="w-full px-[24px] pb-[20px]">
          <h2 className="pb-[4px] text-base font-bold text-ink">내 계좌</h2>
          {others.map((account) => (
            <AccountRow
              key={account.accountId}
              account={account}
              onSelect={(a) => choose(a.accountNumber)}
            />
          ))}
        </section>
      ) : null}

      <BottomActions>
        <AppButton type="submit" disabled={!ready}>
          다음
        </AppButton>
      </BottomActions>
    </form>
  );
}
