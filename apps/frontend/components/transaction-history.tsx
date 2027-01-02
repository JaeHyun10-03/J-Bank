"use client";

import { useState } from "react";
import { AppButton } from "@/components/app-button";
import { ErrorText, StateText } from "@/components/screen-parts";
import { SelectField, TextField } from "@/components/text-field";
import { formatWon } from "@/lib/format";
import {
  groupByDay,
  transactionTime,
  uniqueTransactions,
  useTransactions,
  type Transaction,
} from "@/lib/transactions";

const TYPE_OPTIONS = [
  { value: "ALL", label: "전체" },
  { value: "DEPOSIT", label: "입금" },
  { value: "WITHDRAWAL", label: "출금" },
  { value: "TRANSFER_IN", label: "이체 입금" },
  { value: "TRANSFER_OUT", label: "이체 출금" },
] as const;

const TYPE_LABEL: Record<string, string> = {
  DEPOSIT: "입금",
  WITHDRAWAL: "출금",
  TRANSFER: "이체",
  INTEREST: "이자",
  MATURITY_PRINCIPAL: "만기 원금",
  TERMINATED_PRINCIPAL: "중도해지 원금",
  UNPAID_PRINCIPAL: "미지급 원금",
  SUBSCRIPTION: "상품 가입",
};

const STATUS_LABEL: Record<string, string> = {
  PENDING: "처리 중",
  PENDING_OTP: "인증 대기",
  FAILED: "실패",
  CANCELLED: "취소됨",
};

/** 한 계좌의 거래내역과 거르기. 내역 탭과 계좌별 내역이 함께 쓴다. */
export function TransactionHistory({ accountId }: { accountId: string }) {
  const [type, setType] = useState("ALL");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const query = useTransactions(accountId, { type, from, to });
  const wrongRange = !!from && !!to && from > to;
  const transactions = uniqueTransactions(query.data?.pages ?? []);

  return (
    <>
      <div className="flex w-full flex-col gap-[12px]">
        <SelectField label="거래 종류" value={type} onChange={(e) => setType(e.target.value)}>
          {TYPE_OPTIONS.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </SelectField>
        <div className="grid w-full grid-cols-[repeat(auto-fit,minmax(9rem,1fr))] gap-[8px]">
          <TextField
            label="시작일"
            type="date"
            value={from}
            onChange={(e) => setFrom(e.target.value)}
          />
          <TextField label="종료일" type="date" value={to} onChange={(e) => setTo(e.target.value)} />
        </div>
      </div>

      {wrongRange ? (
        <ErrorText>시작일이 종료일보다 늦어요. 날짜를 다시 골라주세요.</ErrorText>
      ) : query.isPending ? (
        <StateText>불러오는 중...</StateText>
      ) : query.isError && transactions.length === 0 ? (
        <div className="flex w-full flex-col gap-[12px]">
          <ErrorText>거래내역을 불러오지 못했습니다.</ErrorText>
          <AppButton variant="secondary" onClick={() => query.refetch()}>
            다시 불러오기
          </AppButton>
        </div>
      ) : transactions.length === 0 ? (
        <StateText>조회된 거래내역이 없습니다.</StateText>
      ) : (
        <>
          {groupByDay(transactions).map((group, i) => (
            <section key={`${group.day}-${i}`} className="w-full">
              <h2 className="text-sm font-semibold text-sub">{group.day}</h2>
              <ul>
                {group.items.map((tx) => (
                  <TransactionRow key={tx.transactionId} tx={tx} />
                ))}
              </ul>
            </section>
          ))}
          {query.isFetchNextPageError ? (
            <ErrorText>다음 내역을 불러오지 못했습니다. 다시 눌러주세요.</ErrorText>
          ) : null}
          {query.hasNextPage ? (
            <AppButton
              variant="secondary"
              disabled={query.isFetchingNextPage}
              onClick={() => query.fetchNextPage()}
            >
              더 보기
            </AppButton>
          ) : null}
        </>
      )}
    </>
  );
}

function TransactionRow({ tx }: { tx: Transaction }) {
  const typeLabel = TYPE_LABEL[tx.type ?? ""] ?? tx.type;
  const completed = tx.status === "COMPLETED";
  const incoming = tx.direction === "IN";
  // 완료된 거래에만 +/-를 붙인다. 인증 대기나 취소는 돈이 움직이지 않았다.
  const amount = completed
    ? `${incoming ? "+" : "-"}${formatWon(tx.amount)}`
    : formatWon(tx.amount);
  const details = [
    transactionTime(tx),
    tx.counterpartyName ? typeLabel : null,
    tx.counterpartyAccountNumber,
  ].filter(Boolean);

  return (
    <li className="flex w-full flex-wrap items-start justify-between gap-x-[12px] gap-y-[4px] border-b border-line py-[14px] last:border-none">
      <div className="flex min-w-0 flex-col gap-[2px]">
        <p className="text-base font-semibold text-ink [overflow-wrap:anywhere]">
          {tx.counterpartyName ?? typeLabel}
          {completed ? null : (
            <span className="ml-[8px] text-sm font-semibold text-danger">
              {STATUS_LABEL[tx.status ?? ""] ?? tx.status}
            </span>
          )}
        </p>
        <p className="text-sm text-sub">{details.join(" · ")}</p>
        {tx.memo ? (
          <p className="text-sm text-sub [overflow-wrap:anywhere]">{tx.memo}</p>
        ) : null}
      </div>
      <div className="ml-auto flex flex-col items-end gap-[2px]">
        <p
          className={
            completed
              ? `text-base font-semibold ${incoming ? "text-point" : "text-ink"}`
              : "text-base text-sub"
          }
        >
          {amount}
        </p>
        {tx.balanceAfter === null || tx.balanceAfter === undefined ? null : (
          <p className="text-sm text-sub">잔액 {formatWon(tx.balanceAfter)}</p>
        )}
      </div>
    </li>
  );
}
