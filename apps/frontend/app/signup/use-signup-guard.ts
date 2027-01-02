"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { useSignupWizardStore } from "@/lib/signup-wizard-store";

/**
 * 화면에 들어올 때 앞 단계 값이 없으면(새로고침·주소 직접 입력) 첫 단계로, 이미 가입을 마쳤으면 홈으로
 * 보낸다. 들어온 순간에만 판단한다. 가입을 마치며 값을 지울 때 다시 판단하면 계좌개설로 가는 이동을
 * 덮어쓴다. false면 화면을 그리지 않는다.
 */
export function useSignupGuard(ready: boolean): boolean {
  const router = useRouter();
  const completed = useSignupWizardStore((s) => s.completed);
  const [redirectTo] = useState(() => (completed ? "/" : ready ? null : "/signup/name"));

  useEffect(() => {
    if (redirectTo) router.replace(redirectTo);
  }, [redirectTo, router]);

  return redirectTo === null;
}
