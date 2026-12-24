import { test, expect } from "@playwright/test";
import { enterPin, queryLocalDb, shownOtpCode, signUp, signUpToOtp, wrongOtpCode } from "./helpers";

// 04번 화면플로우차트 4절 회원가입 및 계좌개설 플로우. eddRequired=true 분기는
// KYC 등급 판정 로직에 의존하는 조건이라 화면 단위 테스트에서만 다룬다.
test("신규 고객이 회원가입부터 계좌개설까지 마친다", async ({ page }) => {
  const { phone } = await signUp(page);

  await page.getByRole("button", { name: "계좌 개설하기" }).click();
  await expect(page.getByText("계좌개설 완료")).toBeVisible();
  await page.getByRole("button", { name: "홈으로" }).click();
  await expect(page).toHaveURL("/");
  expect(
    queryLocalDb(
      `SELECT count(*) FROM accounts a JOIN customers c USING (customer_id) WHERE c.login_id = '${phone}'`,
    ),
  ).toBe("1");
});

test("인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다", async ({ page }) => {
  const { phone } = await signUpToOtp(page);
  await page.getByLabel("인증번호").fill(await wrongOtpCode(page));
  await page.getByRole("button", { name: "확인" }).click();
  await expect(page.getByText("인증번호가 일치하지 않습니다.")).toBeVisible();
  await expect(page).toHaveURL(/\/signup\/otp/);

  await page.getByLabel("인증번호").fill(await shownOtpCode(page));
  await page.getByRole("button", { name: "확인" }).click();
  await page.waitForURL("**/signup/pin");

  // 인증을 마친 번호는 다시 인증하지 않고 이어 간다.
  await page.goBack();
  await page.waitForURL("**/signup/phone");
  await expect(page.getByLabel("휴대폰번호")).toHaveValue(
    phone.replace(/(\d{3})(\d{4})(\d{4})/, "$1-$2-$3"),
  );
  await page.getByRole("button", { name: "다음" }).click();
  await page.waitForURL("**/signup/pin");

  // 새로고침하면 값이 지워지고 처음 단계로 돌아간다.
  await page.reload();
  await page.waitForURL("**/signup/name");
  await expect(page.getByLabel("이름")).toHaveValue("");
});

test("가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다", async ({ page }) => {
  await signUp(page);
  let requests = 0;
  page.on("request", (r) => {
    if (r.method() === "POST" && r.url().endsWith("/api/v1/customers")) requests += 1;
  });
  await page.goBack();
  // 가입 단계는 열리지 않고 홈으로 간다.
  await page.waitForURL("/");
  await expect(page.getByText("보유한 계좌가 없습니다.")).toBeVisible();
  expect(requests).toBe(0);
});

test("이미 가입한 휴대폰번호면 로그인으로 안내한다", async ({ page }) => {
  const { phone } = await signUp(page);
  await page.context().clearCookies();

  // 같은 번호로는 30초 안에 인증번호를 다시 받을 수 없어 서버의 가입 거절만 흉내 낸다.
  await page.route("**/api/v1/customers", (route) =>
    route.fulfill({
      status: 409,
      json: { success: false, error: { code: "ACC_011_DUPLICATE_LOGIN_ID", message: "중복" } },
    }),
  );
  const again = await signUpToOtp(page);
  expect(again.phone).not.toBe(phone);
  await page.getByLabel("인증번호").fill(await shownOtpCode(page));
  await page.getByRole("button", { name: "확인" }).click();
  await page.waitForURL("**/signup/pin");
  await enterPin(page, "135790135790");
  await expect(page.getByText("이미 가입한 계정이 있어요")).toBeVisible();
  await page.getByRole("link", { name: "로그인하러 가기" }).click();
  await page.waitForURL(/\/login/);
});
