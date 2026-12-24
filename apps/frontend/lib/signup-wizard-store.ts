import { create } from "zustand";

/** 가입 전체 단계: 이름, 주민등록번호, 휴대폰번호, 인증번호, 간편비밀번호, 계좌개설. */
export const SIGNUP_STEPS = 6;

/**
 * 가입 단계 화면이 함께 쓰는 값. 주민등록번호와 인증번호를 담기 때문에 브라우저 저장소에 남기지 않는다.
 * 새로고침하면 비워지고 첫 단계로 돌아간다.
 */
type SignupWizardState = {
  name: string;
  ssnFront: string;
  ssnBack: string;
  phone: string;
  /** 서버가 발급한 인증의 ID. 가입 요청에 함께 보낸다. */
  verificationId: string;
  /** 이 화면의 시계로 계산한 인증번호 만료 시각(ms). */
  otpExpiresAt: number;
  /** 다시 받기를 누를 수 있는 시각(ms). */
  resendAt: number;
  /** 데모 설정을 켠 서버에서만 온다. */
  demoOtpCode: string;
  verified: boolean;
  /** 가입을 마쳤다. 뒤로 가도 가입 단계로 돌아가지 않게 한다. */
  completed: boolean;
  /** 가입 직후의 계좌개설 화면이다. 진행 표시의 마지막 단계를 보인다. 나중에 여는 추가 계좌에는 보이지 않는다. */
  atLastStep: boolean;
  setName: (name: string) => void;
  setSsn: (ssnFront: string, ssnBack: string) => void;
  setVerification: (verification: {
    phone: string;
    verificationId: string;
    otpExpiresAt: number;
    resendAt: number;
    demoOtpCode: string;
  }) => void;
  setVerified: () => void;
  clearVerification: () => void;
  complete: () => void;
  leaveLastStep: () => void;
  reset: () => void;
};

const noVerification = {
  verificationId: "",
  otpExpiresAt: 0,
  resendAt: 0,
  demoOtpCode: "",
  verified: false,
};

const initialState = {
  name: "",
  ssnFront: "",
  ssnBack: "",
  phone: "",
  ...noVerification,
  completed: false,
  atLastStep: false,
};

export const useSignupWizardStore = create<SignupWizardState>()((set) => ({
  ...initialState,
  setName: (name) => set({ name }),
  setSsn: (ssnFront, ssnBack) => set({ ssnFront, ssnBack }),
  // 새 인증을 받으면 앞서 마친 인증은 버린다. 번호를 바꾸면 이 길로만 들어와 반드시 다시 확인받는다.
  setVerification: (verification) => set({ ...verification, verified: false }),
  setVerified: () => set({ verified: true, demoOtpCode: "" }),
  clearVerification: () => set(noVerification),
  complete: () => set({ ...initialState, completed: true, atLastStep: true }),
  leaveLastStep: () => set({ atLastStep: false }),
  reset: () => set(initialState),
}));
