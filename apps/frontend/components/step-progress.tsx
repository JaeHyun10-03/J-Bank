/** 회원가입 단계 화면 상단에 붙는 진행률 바. step은 1부터 시작하는 현재 단계. */
export function StepProgress({ step, total }: { step: number; total: number }) {
  return (
    <div
      role="progressbar"
      aria-label="가입 진행"
      aria-valuemin={1}
      aria-valuemax={total}
      aria-valuenow={step}
      aria-valuetext={`${total}단계 중 ${step}단계`}
      className="flex w-full gap-[4px] px-[24px] pt-[14px]"
    >
      {Array.from({ length: total }).map((_, i) => (
        <div
          key={i}
          className={i < step ? "h-[4px] flex-1 rounded-full bg-brand" : "h-[4px] flex-1 rounded-full bg-line"}
        />
      ))}
    </div>
  );
}
