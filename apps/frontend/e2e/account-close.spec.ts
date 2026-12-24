import { test, expect } from "@playwright/test";
import {
  SEED_CUSTOMERS,
  accountIdByAccountNumber,
  enterAmount,
  login,
  openNewAccount,
  primaryAccountNumber,
  signUp,
} from "./helpers";

// 04번 화면플로우차트 8절 계좌해지 플로우. 매번 새 계좌를 만들어 해지하므로 기존
// seed 계좌 잔액에 영향을 주지 않는다.
test.describe("계좌해지", () => {
  test("잔액이 0원인 계좌는 바로 해지된다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    const accountNumber = await openNewAccount(page);
    const accountId = accountIdByAccountNumber(accountNumber);

    await page.goto(`/accounts/${accountId}/close`);
    await page.getByRole("button", { name: "계좌해지" }).click();
    await page.getByRole("button", { name: "해지할게요" }).click();
    await expect(page.getByText("계좌해지 완료")).toBeVisible();
  });

  test("잔액이 남아있으면 해지가 거절된다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    const accountNumber = await openNewAccount(page);
    const accountId = accountIdByAccountNumber(accountNumber);

    await page.goto(`/accounts/${accountId}/deposit`);
    await enterAmount(page, "5000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.getByRole("button", { name: "입금하기" }).click();
    await expect(page.getByText("입금됐어요")).toBeVisible();

    await page.goto(`/accounts/${accountId}/close`);
    await page.getByRole("button", { name: "계좌해지" }).click();
    await page.getByRole("button", { name: "해지할게요" }).click();
    await expect(page.getByText("잔액을 0원으로 만든 후 다시 시도해주세요.")).toBeVisible();
  });

  test("가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    const accountNumber = await openNewAccount(page);
    const accountId = accountIdByAccountNumber(accountNumber);

    await page.goto(`/accounts/${accountId}/deposit`);
    await enterAmount(page, "10000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.getByRole("button", { name: "입금하기" }).click();
    await expect(page.getByText("입금됐어요")).toBeVisible();

    // 넣은 돈을 모두 상품에 가입해 잔액을 0원으로 만든다.
    await page.goto("/products/j-farm/subscribe");
    await page.getByText(accountNumber).click();
    await enterAmount(page, "10000");
    await page.getByRole("button", { name: "가입하기" }).click();
    await expect(page.getByText(/계약번호/)).toBeVisible();

    await page.goto(`/accounts/${accountId}/close`);
    await page.getByRole("button", { name: "계좌해지" }).click();
    await page.getByRole("button", { name: "해지할게요" }).click();
    await expect(page.getByText(/가입 중인 상품이 있어 해지할 수 없습니다/)).toBeVisible();
    await expect(page.getByText("계좌해지 완료")).toHaveCount(0);
  });

  // 회귀: 먼저 만든 계좌를 해지하면 홈이 그 계좌를 계속 대표로 써서 입금·이체가 거절됐다.
  test("먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다", async ({ page }) => {
    await signUp(page);
    const first = await openNewAccount(page);
    const second = await openNewAccount(page);
    await expect(page.getByText(`입출금통장 ${first}`)).toBeVisible();

    await page.goto(`/accounts/${accountIdByAccountNumber(first)}/close`);
    await page.getByRole("button", { name: "계좌해지" }).click();
    await page.getByRole("button", { name: "해지할게요" }).click();
    await expect(page.getByText("계좌해지 완료")).toBeVisible();
    await page.getByRole("button", { name: "홈으로" }).click();

    await expect(page.getByText(`입출금통장 ${second}`)).toBeVisible();
    await expect(page.getByText(first)).toHaveCount(0);
    expect(await primaryAccountNumber(page)).toBe(second);

    await page.goto(`/accounts/${accountIdByAccountNumber(second)}/deposit`);
    await enterAmount(page, "5000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.getByRole("button", { name: "입금하기" }).click();
    await expect(page.getByText("입금됐어요")).toBeVisible();

    // 입금으로 계좌 행이 갱신된 뒤에도 대표가 그대로다.
    await page.goto("/");
    await expect(page.getByText(`입출금통장 ${second}`)).toBeVisible();
    await expect(page.getByText(first)).toHaveCount(0);
  });
});
