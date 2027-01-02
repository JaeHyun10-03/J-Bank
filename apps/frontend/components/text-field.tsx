import { forwardRef, useId } from "react";
import { cn } from "@/lib/utils";

const CONTROL =
  "min-h-[56px] w-full min-w-0 rounded-control border border-line bg-white px-[18px] text-lg font-medium text-ink placeholder:font-normal placeholder:text-sub aria-invalid:border-danger disabled:bg-panel disabled:text-off";

type FieldProps = {
  label: string;
  /** 있으면 입력칸 아래에 이유를 보이고 스크린리더에도 알린다. */
  error?: string | null;
  hint?: string;
  /** 입력칸 오른쪽 안에 놓는 것(남은 시간 등). */
  trailing?: React.ReactNode;
};

function FieldFrame({
  id,
  label,
  error,
  hint,
  trailing,
  children,
}: FieldProps & { id: string; children: React.ReactNode }) {
  return (
    <div className="flex w-full min-w-0 flex-col gap-[8px]">
      <label htmlFor={id} className="text-sm font-medium text-sub">
        {label}
      </label>
      <div className="relative w-full">
        {children}
        {trailing ? (
          <div className="absolute inset-y-0 right-[18px] flex items-center">{trailing}</div>
        ) : null}
      </div>
      {error ? (
        <p id={`${id}-note`} role="alert" className="text-sm text-danger">
          {error}
        </p>
      ) : hint ? (
        <p id={`${id}-note`} className="text-sm text-sub">
          {hint}
        </p>
      ) : null}
    </div>
  );
}

/** 이름표·오류가 붙은 한 줄 입력칸. */
export const TextField = forwardRef<
  HTMLInputElement,
  FieldProps & React.InputHTMLAttributes<HTMLInputElement>
>(function TextField({ label, error, hint, trailing, className, ...props }, ref) {
  const id = useId();
  return (
    <FieldFrame id={id} label={label} error={error} hint={hint} trailing={trailing}>
      <input
        ref={ref}
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={error || hint ? `${id}-note` : undefined}
        className={cn(CONTROL, className)}
        {...props}
      />
    </FieldFrame>
  );
});

/** 입력칸과 같은 모양의 목록 고르기. */
export function SelectField({
  label,
  error,
  hint,
  className,
  children,
  ...props
}: FieldProps & React.SelectHTMLAttributes<HTMLSelectElement>) {
  const id = useId();
  return (
    <FieldFrame id={id} label={label} error={error} hint={hint}>
      <select
        id={id}
        aria-invalid={error ? true : undefined}
        aria-describedby={error || hint ? `${id}-note` : undefined}
        className={cn(CONTROL, className)}
        {...props}
      >
        {children}
      </select>
    </FieldFrame>
  );
}

/** 입력칸과 같은 모양의 여러 줄 입력. 쓴 글자 수를 함께 보인다. */
export function TextAreaField({
  label,
  error,
  value,
  maxLength,
  className,
  ...props
}: Omit<FieldProps, "hint" | "trailing"> & {
  value: string;
  maxLength: number;
} & React.TextareaHTMLAttributes<HTMLTextAreaElement>) {
  const id = useId();
  return (
    <FieldFrame id={id} label={label} error={error} hint={`${value.length}/${maxLength}자`}>
      <textarea
        id={id}
        rows={3}
        value={value}
        maxLength={maxLength}
        aria-invalid={error ? true : undefined}
        aria-describedby={`${id}-note`}
        className={cn(CONTROL, "block py-[14px]", className)}
        {...props}
      />
    </FieldFrame>
  );
}
