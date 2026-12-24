import { Landmark } from "lucide-react";
import { formatWon } from "@/lib/format";
import type { MyAccount } from "@/lib/my-accounts";

/** 내 계좌 하나를 고르는 줄. 잔액을 함께 보여 어느 계좌인지 알아볼 수 있게 한다. */
export function AccountRow({
  account,
  onSelect,
}: {
  account: MyAccount;
  onSelect: (account: MyAccount) => void;
}) {
  return (
    <button
      type="button"
      onClick={() => onSelect(account)}
      className="flex min-h-[64px] w-full items-center gap-[14px] rounded-control py-[8px] text-left"
    >
      <span className="flex size-[40px] shrink-0 items-center justify-center rounded-full bg-point-soft">
        <Landmark className="size-[18px] text-brand" strokeWidth={1.8} aria-hidden />
      </span>
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="text-base font-semibold text-ink">입출금통장</span>
        <span className="text-sm text-sub">{account.accountNumber}</span>
      </span>
      <span className="shrink-0 text-base font-medium text-ink">{formatWon(account.balance)}</span>
    </button>
  );
}
