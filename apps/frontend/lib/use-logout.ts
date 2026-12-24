"use client";

import { useRouter } from "next/navigation";
import { useQueryClient } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import { useAuthStore } from "@/lib/auth-store";
import { clearUnresolved } from "@/lib/money-request";
import { useSignupWizardStore } from "@/lib/signup-wizard-store";
import { useTransferWizardStore } from "@/lib/transfer-wizard-store";

/**
 * 로그아웃. 서버 요청이 실패해도 화면의 정보는 지운다. 같은 탭을 이어 쓰는 다음 사람에게 앞 사람의
 * 계좌·거래내역(조회 캐시)과 이체 정보, 결과를 모르는 요청, 데모 인증번호가 보이지 않게 모두 비운다.
 */
export function useLogout() {
  const router = useRouter();
  const queryClient = useQueryClient();

  return async () => {
    try {
      await apiClient.post("/auth/logout");
    } catch {
      // 서버가 응답하지 않아도 이 기기에서는 나간다.
    } finally {
      useAuthStore.getState().logout();
      useTransferWizardStore.getState().reset();
      useSignupWizardStore.getState().reset();
      clearUnresolved();
      queryClient.clear();
      router.push("/login");
    }
  };
}
