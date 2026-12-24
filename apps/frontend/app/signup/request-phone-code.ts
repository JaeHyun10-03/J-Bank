import { apiClient } from "@/lib/api-client";
import { otpExpiry } from "@/lib/otp";
import { useSignupWizardStore } from "@/lib/signup-wizard-store";
import type { components } from "@/types/api";

type ApiResponsePhoneVerification = components["schemas"]["ApiResponsePhoneVerificationResponse"];

/** 서버는 같은 번호의 재발송을 30초 동안 거절한다. */
const RESEND_COOLDOWN_MS = 30_000;

/** 인증번호를 새로 받아 가입 값에 담는다. 이전 번호는 서버에서 무효가 된다. */
export async function requestPhoneCode(phone: string): Promise<void> {
  const response = await apiClient.post<ApiResponsePhoneVerification>(
    "/customers/phone-verifications",
    { phone },
  );
  const data = response.data.data;
  useSignupWizardStore.getState().setVerification({
    phone,
    verificationId: data?.verificationId ?? "",
    otpExpiresAt: otpExpiry(),
    resendAt: Date.now() + RESEND_COOLDOWN_MS,
    demoOtpCode: data?.demoOtpCode ?? "",
  });
}
