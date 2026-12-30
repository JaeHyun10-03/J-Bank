import { create } from "zustand";
import type { SentRequest } from "@/lib/money-request";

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
  /** 인증 결과를 모르게 되면 같은 이체를 새로 만들지 않게 이 키로 이어 간다. */
  sent: SentRequest;
  /** 돈이 나가는 계좌. 결과를 모를 때 이 계좌의 내역을 보여준다. */
  sourceAccountId: string;
  /** 인증 요청의 결과를 모르는지. 화면을 나갔다 와도 취소됐다고 단정하지 않게 여기에 둔다. */
  uncertain: boolean;
  setInput: (input: TransferInput) => void;
  setPendingOtp: (otp: {
    transactionId: string;
    otpExpiresAt: string;
    demoOtpCode: string;
    sent: SentRequest;
    sourceAccountId: string;
    uncertain?: boolean;
  }) => void;
  reset: () => void;
};

/** 가져오기에서 온 인증인지. 돈이 나가는 계좌가 화면의 계좌와 다르다. 일반 송금은 인증 전까지 비어 있다. */
export function isPull(state: { sourceAccountId: string }, accountId: string) {
  return !!state.sourceAccountId && state.sourceAccountId !== accountId;
}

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
  sent: { payload: "", key: "" },
  sourceAccountId: "",
  uncertain: false,
};

export const useTransferWizardStore = create<TransferWizardState>()((set) => ({
  ...initialState,
  // 새로 입력한 이체에 앞 이체의 인증 정보가 남지 않게 함께 비운다.
  setInput: (input) => set({ ...initialState, ...input }),
  setPendingOtp: ({ uncertain = false, ...otp }) => set({ ...otp, uncertain }),
  reset: () => set(initialState),
}));
