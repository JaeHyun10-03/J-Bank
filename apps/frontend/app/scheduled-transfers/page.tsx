"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useInfiniteQuery } from "@tanstack/react-query";
import { AppButton, AppLinkButton } from "@/components/app-button";
import { MobileNavBar } from "@/components/mobile-nav-bar";
import { MobileScreen } from "@/components/mobile-screen";
import { BottomActions, ErrorText, ScreenTitle, StateText } from "@/components/screen-parts";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import {
  failureReason,
  formatDate,
  repeatLabel,
  RUN_STATUS_LABEL,
  SCHEDULE_STATUS_LABEL,
  scheduledTransfersKey,
  scheduleTitle,
  type ScheduledTransfer,
} from "@/lib/scheduled-transfers";
import type { components } from "@/types/api";

type ApiResponsePage =
  components["schemas"]["ApiResponsePageResponseScheduledTransferResponse"];

export default function ScheduledTransfersPage() {
  const router = useRouter();
  const customerId = useAuthStore((state) => state.customerId);

  const query = useInfiniteQuery({
    queryKey: [...scheduledTransfersKey(customerId), "list"],
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      const response = await apiClient.get<ApiResponsePage>("/scheduled-transfers", {
        params: { page: pageParam, size: 20 },
      });
      return response.data.data;
    },
    getNextPageParam: (last) => {
      const next = (last?.page ?? 0) + 1;
      return next < (last?.totalPages ?? 0) ? next : undefined;
    },
    enabled: !!customerId,
  });
  const items = (query.data?.pages ?? []).flatMap((page) => page?.content ?? []);

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle>예약·자동이체</ScreenTitle>
      <div className="flex w-full flex-col px-[24px] pb-[24px]">
        {query.isPending ? (
          <StateText>불러오는 중...</StateText>
        ) : query.isError && items.length === 0 ? (
          <ErrorText>예약·자동이체를 불러오지 못했습니다.</ErrorText>
        ) : items.length === 0 ? (
          <StateText>등록한 예약·자동이체가 없어요.</StateText>
        ) : (
          <ul>
            {items.map((item) => (
              <li key={item.scheduledTransferId} className="border-b border-line last:border-none">
                <ScheduleRow item={item} />
              </li>
            ))}
          </ul>
        )}
        {query.isFetchNextPageError ? (
          <ErrorText>다음 목록을 불러오지 못했습니다. 다시 눌러주세요.</ErrorText>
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
      </div>
      <BottomActions>
        <AppLinkButton href="/scheduled-transfers/new">예약·자동이체 등록하기</AppLinkButton>
      </BottomActions>
    </MobileScreen>
  );
}

function ScheduleRow({ item }: { item: ScheduledTransfer }) {
  const lastRun = item.lastRun;
  const reason = failureReason(lastRun?.failureCode);
  return (
    <Link
      href={`/scheduled-transfers/${item.scheduledTransferId}`}
      className="flex w-full flex-col gap-[4px] rounded-control py-[16px]"
    >
      <span className="flex items-start justify-between gap-[12px]">
        <span className="text-base font-semibold text-ink [overflow-wrap:anywhere]">
          {scheduleTitle(item)}
        </span>
        <span className="shrink-0 text-sm font-semibold text-sub">
          {SCHEDULE_STATUS_LABEL[item.status ?? ""] ?? item.status}
        </span>
      </span>
      <span className="text-sm text-sub">{repeatLabel(item.repeatType, item.dayOfMonth)}</span>
      {item.status === "PENDING_OTP" ? (
        <span className="text-sm text-danger">인증하지 않아 아직 등록되지 않았어요</span>
      ) : item.nextDueDate ? (
        <span className="text-sm text-sub">다음 실행일 {formatDate(item.nextDueDate)}</span>
      ) : null}
      {lastRun ? (
        <span className={`text-sm ${reason ? "text-danger" : "text-sub"}`}>
          지난 결과 {formatDate(lastRun.dueDate)} {RUN_STATUS_LABEL[lastRun.status ?? ""]}
          {reason ? ` · ${reason}` : ""}
        </span>
      ) : null}
    </Link>
  );
}
