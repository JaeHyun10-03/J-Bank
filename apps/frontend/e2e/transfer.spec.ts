import { test, expect, type Page } from "@playwright/test";
import {
  SEED_CUSTOMERS,
  accountNumberByLoginId,
  depositToPrimary,
  enterAmount,
  enterRecipient,
  expireOtp,
  login,
  otpRedisClient,
  queryLocalDb,
  resetRecipientLookups,
  shownOtpCode,
  wrongOtpCode,
} from "./helpers";

// 04번 화면플로우차트 6절 계좌이체 플로우. 임계금액(1000만원) 기준 이하/초과
// 두 경로와 OTP 불일치/만료 두 실패 경로.
test.describe("계좌이체", () => {
  let leeAccountNumber: string;

  test.beforeAll(async () => {
    await resetRecipientLookups(SEED_CUSTOMERS.kim.loginId);
    leeAccountNumber = accountNumberByLoginId(SEED_CUSTOMERS.lee.loginId);
  });

  test("임계금액 이하 이체는 OTP 없이 바로 완료된다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "100000");

    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "50000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.waitForURL(/\/transfer\/confirm/);
    await page.getByRole("button", { name: "보내기" }).click();
    await expect(page.getByText(/이서연님에게\s*50,000원을 보냈어요/)).toBeVisible();

    // 완료 화면의 잔액이 DB와 같고, 내역 맨 위에 방금 보낸 이체가 출금으로 나온다.
    const from = queryLocalDb(
      `SELECT a.current_balance_cache::bigint FROM accounts a JOIN customers c USING (customer_id) WHERE c.login_id = 'kim01' AND a.status = 'ACTIVE' ORDER BY a.account_id LIMIT 1`,
    );
    const balance = `${Number(from).toLocaleString("ko-KR")}원`;
    await expect(page.getByText(balance, { exact: true })).toBeVisible();
    await page.getByRole("button", { name: "확인" }).click();
    await page.getByRole("link", { name: "내역" }).click();
    const latest = page.locator("li").first();
    await expect(latest).toContainText("이서연");
    await expect(latest).toContainText("-50,000원");
    await expect(latest).toContainText(`잔액 ${balance}`);
  });

  test("없는 계좌번호로는 다음 단계로 갈 수 없다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await page.getByRole("link", { name: "이체하기" }).click();
    await page.getByLabel("받는 계좌번호").fill("999-999999-9");
    await expect(page.getByText("계좌번호를 다시 확인해주세요.")).toBeVisible();
    await expect(page.getByRole("button", { name: "다음" })).toBeDisabled();
  });

  test("임계금액 초과 이체는 OTP 인증 후 완료된다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "15000000");

    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "11000000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.waitForURL(/\/transfer\/confirm/);

    const [response] = await Promise.all([
      page.waitForResponse((r) => /\/transfers$/.test(r.url()) && r.request().method() === "POST"),
      page.getByRole("button", { name: "보내기" }).click(),
    ]);
    const body = await response.json();
    expect(body.data.status).toBe("PENDING_OTP");

    await page.waitForURL(/\/transfer\/otp/);
    await expect(page.getByText(/실제 문자는 보내지 않습니다/)).toBeVisible();
    await page.getByLabel("인증번호").fill(await shownOtpCode(page));
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText("보냈어요")).toBeVisible();
  });

  test("OTP를 틀리면 불일치 안내가 뜬다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "11000000");

    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "11000000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.getByRole("button", { name: "보내기" }).click();
    await page.waitForURL(/\/transfer\/otp/);

    await page.getByLabel("인증번호").fill(await wrongOtpCode(page));
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText("인증번호가 일치하지 않습니다")).toBeVisible();
  });

  test("OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "11000000");

    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "11000000");
    await page.getByRole("button", { name: "다음" }).click();

    const [response] = await Promise.all([
      page.waitForResponse((r) => /\/transfers$/.test(r.url()) && r.request().method() === "POST"),
      page.getByRole("button", { name: "보내기" }).click(),
    ]);
    const body = await response.json();
    const transactionId = body.data.transactionId as string;
    await page.waitForURL(/\/transfer\/otp/);

    const redis = otpRedisClient();
    try {
      await expireOtp(redis, transactionId);
    } finally {
      redis.disconnect();
    }

    await page.getByLabel("인증번호").fill("000000");
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText(/이체가 취소됐어요/)).toBeVisible();
    await page.getByRole("button", { name: "이체 다시 시도하기" }).click();
    await page.waitForURL(/\/transfer$/);
    await expect(page.getByText("어디로 보낼까요?")).toBeVisible();
    expect(
      queryLocalDb(`SELECT status FROM transactions WHERE transaction_id = ${Number(transactionId)}`),
    ).toBe("CANCELLED");
  });

  test("이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "100000");
    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "1234");
    await page.getByRole("button", { name: "다음" }).click();
    await page.waitForURL(/\/transfer\/confirm/);
    await page.getByLabel("받는 사람에게 보일 메모").fill("점심");
    const before = transferCount();
    await loseResponseOnce(page, "**/api/v1/transfers");
    await page.getByRole("button", { name: "보내기" }).click();
    await expect(page.getByText(/처리 결과를 확인하지 못했습니다/)).toBeVisible();
    expect(transferCount()).toBe(before + 1);

    await page.getByRole("button", { name: "뒤로가기" }).click();
    await page.waitForURL(/\/transfer$/);
    await page.getByRole("button", { name: "다음" }).click();
    await page.waitForURL(/\/transfer\/confirm/);
    await expect(page.getByText(/앞서 결과를 확인하지 못한 같은 요청/)).toBeVisible();
    await page.getByRole("button", { name: "보내기" }).click();
    await expect(page.getByText("보냈어요")).toBeVisible();
    expect(transferCount()).toBe(before + 1);
  });

  test("고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다", async ({ page }) => {
    await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
    await depositToPrimary(page, "11000000");
    await page.getByRole("link", { name: "이체", exact: true }).click();
    await page.waitForURL(/\/transfer$/);
    await enterRecipient(page, leeAccountNumber, SEED_CUSTOMERS.lee.name);
    await enterAmount(page, "11000000");
    await page.getByRole("button", { name: "다음" }).click();
    await page.getByRole("button", { name: "보내기" }).click();
    await page.waitForURL(/\/transfer\/otp/);

    const code = await shownOtpCode(page);
    await loseResponseOnce(page, "**/otp-verifications");
    await page.getByLabel("인증번호").fill(code);
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText(/처리 결과를 확인하지 못했습니다/)).toBeVisible();
    await page.getByLabel("인증번호").fill(code);
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText(/이미 보내졌거나 취소됐어요/)).toBeVisible();
    await expect(page.getByText(/빠져나가지 않았어요/)).toHaveCount(0);

    await page.getByRole("button", { name: "거래내역 확인하기" }).click();
    await page.waitForURL(/\/transactions$/);
    const latest = page.locator("li").first();
    await expect(latest).toContainText("-11,000,000원");
    await expect(latest).not.toContainText("취소");
  });
});

/** 서버는 요청을 처리했지만 응답이 브라우저에 닿지 않은 상황을 한 번 만든다. */
async function loseResponseOnce(page: Page, url: string) {
  await page.route(
    url,
    async (route) => {
      await route.fetch();
      await route.abort();
    },
    { times: 1 },
  );
}

function transferCount(): number {
  return Number(
    queryLocalDb(
      `SELECT count(*) FROM transactions t JOIN accounts a ON a.account_id = t.from_account_id JOIN customers c USING (customer_id) WHERE c.login_id = 'kim01' AND t.transaction_type = 'TRANSFER'`,
    ),
  );
}
