"use client";

import { useState } from "react";
import { AdminButton, Card, PageTitle } from "@/components/admin/parts";
import { ErrorText } from "@/components/screen-parts";
import { TextField } from "@/components/text-field";
import { adminClient } from "@/lib/admin/client";
import { useOperator } from "@/lib/admin/operator";
import { PASSWORD_HINT, passwordProblem } from "@/lib/admin/password-rule";
import { useAction } from "@/lib/admin/use-action";

export default function AdminPasswordPage() {
  const { operator, isDemo } = useOperator();
  const [current, setCurrent] = useState("");
  const [next, setNext] = useState("");
  const [again, setAgain] = useState("");
  const [problem, setProblem] = useState<{ next?: string; again?: string }>({});
  // 바꾸면 서버가 모든 로그인을 끊는다. 이어지는 조회가 401을 받아 로그인 화면으로 간다.
  const { run, pending, error } = useAction(
    () => adminClient.post("/admin/me/password", { currentPassword: current, newPassword: next }),
    () => window.location.assign("/admin/login"),
  );

  if (isDemo) {
    return <PageTitle description="체험 계정은 비밀번호가 없어요.">내 비밀번호</PageTitle>;
  }
  return (
    <>
      <PageTitle
        description={
          operator.passwordChangeRequired
            ? "임시 비밀번호로 들어왔어요. 새 비밀번호로 바꾸면 다른 기능을 쓸 수 있어요."
            : "바꾸면 모든 기기에서 로그아웃돼요. 새 비밀번호로 다시 로그인해주세요."
        }
      >
        내 비밀번호
      </PageTitle>
      <Card>
        <form
          noValidate
          className="flex max-w-[420px] flex-col gap-[16px]"
          onSubmit={(e) => {
            e.preventDefault();
            const found = {
              next:
                passwordProblem(next) ??
                (next === current ? "지금 비밀번호와 달라야 해요." : undefined),
              again: next === again ? undefined : "새 비밀번호와 달라요.",
            };
            setProblem(found);
            if (!found.next && !found.again) void run();
          }}
        >
          <TextField
            label="현재 비밀번호"
            type="password"
            autoComplete="current-password"
            value={current}
            onChange={(e) => setCurrent(e.target.value)}
          />
          <TextField
            label="새 비밀번호"
            type="password"
            autoComplete="new-password"
            hint={PASSWORD_HINT}
            error={problem.next}
            value={next}
            onChange={(e) => setNext(e.target.value)}
          />
          <TextField
            label="새 비밀번호 확인"
            type="password"
            autoComplete="new-password"
            error={problem.again}
            value={again}
            onChange={(e) => setAgain(e.target.value)}
          />
          <ErrorText>{error}</ErrorText>
          <AdminButton
            type="submit"
            variant="primary"
            className="self-start"
            disabled={pending || !current || !next || !again}
          >
            비밀번호 바꾸기
          </AdminButton>
        </form>
      </Card>
    </>
  );
}
