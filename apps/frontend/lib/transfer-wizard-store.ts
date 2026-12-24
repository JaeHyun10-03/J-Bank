import { create } from "zustand";

/** 이체 입력 → 확인 → 인증번호 화면이 함께 쓰는 값. 이름과 인증번호가 있어 브라우저 저장소에 남기지 않는다. */
type TransferInput = {
  /** 출금 계좌의 ID. 다른 계좌에서 새로 시작한 이체에 앞 입력이 섞이지 않게 비교한다. */
  accountId: string;
  fromAccountNumber: string;
  toAccountNumber: string;
  /** 예금주 조회로 확인한 이름. */
  recipientName: string;
  amount: number;
  memo: string;
};

type TransferWizardState = TransferInput & {
  transactionId: string;
  /** 응답에는 만료 시각이 없어 인증 대기 응답을 받은 때부터 직접 센다. */
  otpExpiresAt: string;
  /** 서버가 데모 설정을 켰을 때만 온다. 없으면 빈 문자열이고 화면에 아무것도 보이지 않는다. */
  demoOtpCode: string;
  setInput: (input: TransferInput) => void;
  setPendingOtp: (otp: {
    transactionId: string;
    otpExpiresAt: string;
    demoOtpCode: string;
  }) => void;
  reset: () => void;
};

const initialState = {
  accountId: "",
  fromAccountNumber: "",
  toAccountNumber: "",
  recipientName: "",
  amount: 0,
  memo: "",
  transactionId: "",
  otpExpiresAt: "",
  demoOtpCode: "",
};

export const useTransferWizardStore = create<TransferWizardState>()((set) => ({
  ...initialState,
  setInput: (input) => set(input),
  setPendingOtp: (otp) => set(otp),
  reset: () => set(initialState),
}));
