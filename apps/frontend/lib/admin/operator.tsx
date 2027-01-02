"use client";

import { createContext, useContext, useState } from "react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { AxiosError } from "axios";
import type { Operator } from "./labels";

type OperatorContext = {
  operator: Operator;
  /** 처리·관리자가 하는 일(정지, 해제, 이상거래). */
  canProcess: boolean;
  /** 관리자만 하는 일(운영자 관리). */
  canManage: boolean;
  isDemo: boolean;
  refreshOperator: () => void;
};

const Context = createContext<OperatorContext | null>(null);

/** 로그인한 운영자와 역할별로 할 수 있는 일. 보이는 것만 고르며, 실제 권한은 서버가 요청마다 판정한다. */
export function useOperator(): OperatorContext {
  const value = useContext(Context);
  if (!value) throw new Error("OperatorProvider 안에서만 쓸 수 있습니다");
  return value;
}

export function createAdminQueryClient() {
  return new QueryClient({
    defaultOptions: {
      queries: {
        // 개인정보 조회는 볼 때마다 감사로그에 남는다. 창을 오갈 때마다 다시 불러 기록을 부풀리지 않는다.
        refetchOnWindowFocus: false,
        // 서버가 거절한 요청은 다시 보내도 같다.
        retry: (count, error) =>
          count < 1 && !(error instanceof AxiosError && (error.response?.status ?? 500) < 500),
      },
    },
  });
}

/**
 * 조회 결과를 운영자마다 따로 둔다. 부모가 운영자 번호를 key로 주므로, 다른 사람이 들어오면 저장소가
 * 통째로 새로 만들어져 앞 사람이 보던 개인정보가 남지 않는다.
 */
export function OperatorProvider({
  operator,
  refreshOperator,
  children,
}: {
  operator: Operator;
  refreshOperator: () => void;
  children: React.ReactNode;
}) {
  const [queryClient] = useState(createAdminQueryClient);
  const canManage = operator.role === "ADMIN";
  return (
    <Context.Provider
      value={{
        operator,
        canProcess: canManage || operator.role === "PROCESSOR",
        canManage,
        isDemo: operator.role === "DEMO",
        refreshOperator,
      }}
    >
      <QueryClientProvider client={queryClient}>{children}</QueryClientProvider>
    </Context.Provider>
  );
}
