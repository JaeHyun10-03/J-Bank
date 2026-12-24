import { test, expect } from "@playwright/test";
import { signUp } from "./helpers";

// 04번 화면플로우차트 4절 회원가입 및 계좌개설 플로우. eddRequired=true 분기는
// KYC 등급 판정 로직에 의존하는 조건이라 이번 스코프에서는 다루지 않는다.
test("신규 고객이 회원가입부터 계좌개설까지 마친다", async ({ page }) => {
  await signUp(page);

  await page.getByRole("button", { name: "계좌 개설하기" }).click();
  await expect(page.getByText("계좌개설 완료")).toBeVisible();
  await page.getByRole("button", { name: "홈으로" }).click();
  await expect(page).toHaveURL("/");
});
