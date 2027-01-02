"use client";

import { useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useInfiniteQuery, useQuery, useQueryClient } from "@tanstack/react-query";
import { isAxiosError } from "axios";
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
import { getApiError } from "@/lib/api-error";
import { useAuthStore } from "@/lib/auth-store";
import { resolveDomainError } from "@/lib/domain-error-map";
import { formatDateTime } from "@/lib/format";
import {
  CLOSED_DAY_NOTICE,
  failureReason,
  formatDate,
  repeatLabel,
  RUN_STATUS_LABEL,
  SCHEDULE_STATUS_LABEL,
  scheduledTransfersKey,
  scheduleTitle,
  type ScheduledRun,
} from "@/lib/scheduled-transfers";
import type { components } from "@/types/api";

type ApiResponseScheduled = components["schemas"]["ApiResponseScheduledTransferResponse"];
type ApiResponseRuns =
  components["schemas"]["ApiResponsePageResponseScheduledTransferRunResponse"];

export default function ScheduledTransferDetailPage() {
  const { scheduledTransferId } = useParams<{ scheduledTransferId: string }>();
  const router = useRouter();
  const queryClient = useQueryClient();
  const customerId = useAuthStore((state) => state.customerId);
  const [asking, setAsking] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const detailQuery = useQuery({
    queryKey: [...scheduledTransfersKey(customerId), scheduledTransferId],
    queryFn: async () => {
      const response = await apiClient.get<ApiResponseScheduled>(
        `/scheduled-transfers/${scheduledTransferId}`,
      );
      return response.data.data;
    },
  });
  const runsQuery = useInfiniteQuery({
    queryKey: [...scheduledTransfersKey(customerId), scheduledTransferId, "runs"],
    initialPageParam: 0,
    queryFn: async ({ pageParam }) => {
      const response = await apiClient.get<ApiResponseRuns>(
        `/scheduled-transfers/${scheduledTransferId}/runs`,
        { params: { page: pageParam, size: 12 } },
      );
      return response.data.data;
    },
    getNextPageParam: (last) => {
      const next = (last?.page ?? 0) + 1;
      return next < (last?.totalPages ?? 0) ? next : undefined;
    },
  });
  const runs = (runsQuery.data?.pages ?? []).flatMap((page) => page?.content ?? []);

  async function cancel() {
    setAsking(false);
    setSubmitting(true);
    setErrorMessage(null);
    try {
      await apiClient.post<ApiResponseScheduled>(
        `/scheduled-transfers/${scheduledTransferId}/cancel`,
      );
    } catch (error) {
      setErrorMessage(resolveDomainError(getApiError(error)).message);
    }
    // 취소와 실행이 겹쳤으면 실행된 결과가 이미 있다. 성공이든 거절이든 서버의 상태를 다시 받는다.
    await queryClient.invalidateQueries({ queryKey: scheduledTransfersKey(customerId) });
    setSubmitting(false);
  }

  const item = detailQuery.data;
  if (!item) {
    const notFound = isAxiosError(detailQuery.error) && detailQuery.error.response?.status === 404;
    return (
      <MobileScreen>
        <MobileNavBar onBack={() => router.back()} />
        {detailQuery.isError ? (
          <ErrorText className="px-[24px] py-[24px]">
            {notFound ? "예약·자동이체를 찾을 수 없습니다." : "예약·자동이체를 불러오지 못했습니다."}
          </ErrorText>
        ) : (
          <StateText>불러오는 중...</StateText>
        )}
      </MobileScreen>
    );
  }

  const cancellable = item.status === "ACTIVE" || item.status === "PENDING_OTP";
  const rows = [
    { label: "상태", value: SCHEDULE_STATUS_LABEL[item.status ?? ""] ?? item.status },
    { label: "반복", value: repeatLabel(item.repeatType, item.dayOfMonth) },
    ...(item.nextDueDate ? [{ label: "다음 실행일", value: formatDate(item.nextDueDate) }] : []),
    ...(item.lastRun?.status === "RETRYING"
      ? [{ label: "다시 시도할 시각", value: formatDateTime(item.nextRunAt) }]
      : []),
    ...(item.endDate ? [{ label: "종료일", value: formatDate(item.endDate) }] : []),
    { label: "받는 계좌", value: item.toAccountNumber },
    { label: "출금 계좌", value: item.fromAccountNumber },
    ...(item.memo ? [{ label: "메모", value: item.memo }] : []),
  ];

  return (
    <MobileScreen>
      <MobileNavBar onBack={() => router.back()} />
      <ScreenTitle
        description={
          item.status === "PENDING_OTP"
            ? "인증하지 않아 아직 등록되지 않았어요. 인증 시간이 지나면 저절로 취소돼요."
            : item.status === "ACTIVE"
              ? CLOSED_DAY_NOTICE
              : undefined
        }
      >
        {scheduleTitle(item)}
      </ScreenTitle>
      <div className="flex w-full flex-col gap-[24px] px-[24px] pb-[24px]">
        <InfoRows rows={rows} />
        <ErrorText>{errorMessage}</ErrorText>
        <section>
          <h2 className="text-base font-bold text-ink">보낸 결과</h2>
          {runsQuery.isPending ? (
            <StateText>불러오는 중...</StateText>
          ) : runsQuery.isError && runs.length === 0 ? (
            <ErrorText>결과를 불러오지 못했습니다.</ErrorText>
          ) : runs.length === 0 ? (
            <StateText>아직 보낸 적이 없어요.</StateText>
          ) : (
            <ul>
              {runs.map((run) => (
                <RunRow key={run.dueDate} run={run} />
              ))}
            </ul>
          )}
          {runsQuery.hasNextPage ? (
            <AppButton
              variant="secondary"
              disabled={runsQuery.isFetchingNextPage}
              onClick={() => runsQuery.fetchNextPage()}
            >
              더 보기
            </AppButton>
          ) : null}
        </section>
      </div>
      {cancellable ? (
        <BottomActions>
          <AppButton variant="danger" disabled={submitting} onClick={() => setAsking(true)}>
            예약 취소하기
          </AppButton>
        </BottomActions>
      ) : null}
      {asking ? (
        <BottomSheet title="예약을 취소할까요?" onClose={() => setAsking(false)}>
          <p className="break-keep pb-[24px] text-base text-sub">
            앞으로의 이체를 모두 멈춰요. 이미 보낸 돈은 돌아오지 않아요.
          </p>
          <AppButton variant="danger" onClick={cancel}>
            취소할게요
          </AppButton>
        </BottomSheet>
      ) : null}
    </MobileScreen>
  );
}

function RunRow({ run }: { run: ScheduledRun }) {
  const reason = failureReason(run.failureCode);
  return (
    <li className="flex w-full flex-col gap-[2px] border-b border-line py-[14px] last:border-none">
      <div className="flex items-baseline justify-between gap-[12px]">
        <p className="text-base font-medium text-ink">{formatDate(run.dueDate)} 예정</p>
        <p className={`shrink-0 text-base font-semibold ${reason ? "text-danger" : "text-ink"}`}>
          {RUN_STATUS_LABEL[run.status ?? ""] ?? run.status}
        </p>
      </div>
      {run.attemptedAt ? (
        <p className="text-sm text-sub">
          {run.status === "SUCCEEDED" ? "실제로 보낸 시각" : "마지막 시도"}{" "}
          {formatDateTime(run.attemptedAt)}
        </p>
      ) : null}
      {reason ? <p className="text-sm text-danger">{reason}</p> : null}
    </li>
  );
}
