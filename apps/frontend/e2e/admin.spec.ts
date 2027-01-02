import { test, expect, type Browser, type Page } from "@playwright/test";
import {
  FIRST_ADMIN,
  accountIdByAccountNumber,
  adminLogin,
  depositToPrimary,
  enterAmount,
  enterRecipient,
  openNewAccount,
  primaryAccountNumber,
  queryLocalDb,
  shownOtpCode,
  signUp,
} from "./helpers";

// 운영자 화면과 고객 화면을 함께 쓰는 흐름. 고객과 운영자를 매번 새로 만들어 같은 DB에서 되풀이할 수 있다.
const run = Date.now().toString().slice(-8);
const TEMPORARY = "temporary-pass-1";
const PASSWORD = "changed-password-1";

/** 사람마다 브라우저를 따로 쓴다. */
async function newPerson(browser: Browser): Promise<Page> {
  return (await browser.newContext()).newPage();
}

/** 관리자가 추가하고, 본인이 임시 비밀번호를 바꾼 뒤 다시 로그인한다. */
async function hire(admin: Page, browser: Browser, loginId: string, role: string): Promise<Page> {
  await admin.goto("/admin/operators");
  await admin.getByRole("button", { name: "운영자 추가" }).click();
  await admin.getByLabel("아이디").fill(loginId);
  await admin.getByLabel("역할").selectOption(role);
  await admin.getByLabel("임시 비밀번호").fill(TEMPORARY);
  await admin.getByRole("button", { name: "추가하기" }).click();
  await expect(admin.getByRole("cell", { name: loginId })).toBeVisible();

  const page = await newPerson(browser);
  await adminLogin(page, loginId, TEMPORARY);
  await page.waitForURL("**/admin/password");
  await expect(page.getByRole("navigation", { name: "어드민 메뉴" })).toHaveCount(0);
  await page.getByLabel("현재 비밀번호").fill(TEMPORARY);
  await page.getByLabel("새 비밀번호", { exact: true }).fill(PASSWORD);
  await page.getByLabel("새 비밀번호 확인").fill(PASSWORD);
  await page.getByRole("button", { name: "비밀번호 바꾸기" }).click();
  await page.waitForURL("**/admin/login");
  await adminLogin(page, loginId, PASSWORD);
  return page;
}

/** 입금한 계좌와 받을 계좌가 있는 새 고객. 이체 화면의 금액 입력까지 간다. */
async function newCustomer(browser: Browser) {
  const page = await newPerson(browser);
  const { name } = await signUp(page);
  await openNewAccount(page);
  const from = await primaryAccountNumber(page);
  const to = await openNewAccount(page);
  await depositToPrimary(page, "20000000");
  return { page, name, from, to, accountId: accountIdByAccountNumber(from) };
}

async function startTransfer(page: Page, accountId: string, to: string, name: string, amount: string) {
  await page.goto(`/accounts/${accountId}/transfer`);
  await enterRecipient(page, to, name);
  await enterAmount(page, amount);
  await page.getByRole("button", { name: "다음" }).click();
  await page.waitForURL(/\/transfer\/confirm/);
  await page.getByRole("button", { name: "보내기" }).click();
}

const accountRow = (accountId: string) =>
  queryLocalDb(
    `SELECT status || '/' || hold_amount::bigint || '/' || current_balance_cache::bigint FROM accounts WHERE account_id = ${accountId}`,
  );

const auditEvents = (accountId: string) =>
  queryLocalDb(
    `SELECT string_agg(event_type, ',' ORDER BY log_id) FROM audit_log WHERE target_type = 'ACCOUNT' AND target_id = '${accountId}' AND event_type <> 'PERSONAL_DATA_VIEWED'`,
  );

test.describe("어드민", () => {
  test.setTimeout(60_000);

  test("정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다", async ({ browser }) => {
    const admin = await newPerson(browser);
    await adminLogin(admin, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
    const first = await hire(admin, browser, `proc-a-${run}`, "PROCESSOR");
    const second = await hire(admin, browser, `proc-b-${run}`, "PROCESSOR");
    const { page: customer, name, from, to, accountId } = await newCustomer(browser);

    // 인증번호를 기다리는 이체를 둔 채로 정지한다.
    await startTransfer(customer, accountId, to, name, "11000000");
    await customer.waitForURL(/\/transfer\/otp/);
    const otp = await shownOtpCode(customer);
    expect(accountRow(accountId)).toBe("ACTIVE/11000000/20000000");

    await first.getByRole("link", { name: "고객·계좌" }).click();
    await first.getByLabel("찾을 항목").selectOption("ACCOUNT_NUMBER");
    await first.getByLabel("검색어").fill(from);
    await first.getByRole("button", { name: "검색", exact: true }).click();
    await expect(first.getByRole("heading", { name: "검색 결과" })).toBeVisible();
    await expect(first.getByRole("row")).toHaveCount(2); // 제목 줄과 고객 한 명
    await first.getByRole("row").nth(1).getByRole("link").click();
    await first.getByRole("link", { name: from }).click();
    await first.getByRole("button", { name: "계좌 정지" }).click();
    await first.getByLabel("정지 사유").fill("도난 신고");
    await first.getByRole("button", { name: "정지하기" }).click();
    await expect(first.getByRole("button", { name: "해제 요청" })).toBeVisible();

    await customer.getByLabel("인증번호").fill(otp);
    await customer.getByRole("button", { name: "확인" }).click();
    await expect(customer.getByText(/보내는 계좌를 지금 쓸 수 없어 이체가 취소됐어요/)).toBeVisible();
    expect(accountRow(accountId)).toBe("SUSPENDED/0/20000000");

    // 요청한 본인에게는 승인 버튼이 없다.
    await first.getByRole("button", { name: "해제 요청" }).click();
    await first.getByLabel("해제 사유").fill("본인 확인 완료");
    await first.getByRole("button", { name: "요청하기" }).click();
    await expect(first.getByRole("button", { name: "요청 취소" })).toBeVisible();
    await expect(first.getByRole("button", { name: "승인", exact: true })).toHaveCount(0);

    await second.getByRole("link", { name: "해제 승인", exact: true }).click();
    await second.getByLabel("처리 상태").selectOption("PENDING");
    const request = second.getByRole("row").filter({ hasText: from });
    await request.getByRole("button", { name: "승인" }).click();
    await second.getByRole("button", { name: "승인하기" }).click();
    await expect(request).toHaveCount(0);
    expect(accountRow(accountId)).toBe("ACTIVE/0/20000000");

    await startTransfer(customer, accountId, to, name, "50000");
    await expect(customer.getByText("보냈어요")).toBeVisible();
    expect(accountRow(accountId)).toBe("ACTIVE/0/19950000");

    expect(auditEvents(accountId)).toBe(
      "ACCOUNT_STATUS_CHANGED,RELEASE_REQUESTED,ACCOUNT_STATUS_CHANGED",
    );
    await second.getByRole("link", { name: "감사로그" }).click();
    await second.getByLabel("대상의 종류").selectOption("ACCOUNT");
    await second.getByLabel("대상의 번호").fill(accountId);
    await second.getByLabel("한 일").selectOption("ACCOUNT_STATUS_CHANGED");
    await second.getByRole("button", { name: "조회", exact: true }).click();
    await expect(second.getByRole("row")).toHaveCount(3);
    await expect(second.getByRole("table")).toContainText("도난 신고");
  });

  test("이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다", async ({ browser }) => {
    const admin = await newPerson(browser);
    await adminLogin(admin, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
    const { page: customer, name, from, to, accountId } = await newCustomer(browser);
    await startTransfer(customer, accountId, to, name, "50000");
    await expect(customer.getByText("보냈어요")).toBeVisible();
    // 탐지는 밤 배치가 한다. 배치가 넣는 것과 같은 행을 넣는다.
    queryLocalDb(
      `INSERT INTO suspicious_transactions (transaction_id, account_id, rule_type, amount, detail, detected_at) SELECT transaction_id, from_account_id, 'RAPID_REPEATED_TRANSFER', amount, '시험', now() FROM transactions WHERE from_account_id = ${accountId}`,
    );

    await admin.getByRole("link", { name: /미확인 이상거래/ }).click();
    const row = admin.getByRole("row").filter({ hasText: from });
    await row.getByRole("button", { name: "맡기" }).click();
    await admin.getByRole("dialog").getByRole("button", { name: "맡기" }).click();
    await expect(row).toHaveCount(0); // 미확인만 보고 있었다
    await admin.getByLabel("처리 상태").selectOption("INVESTIGATING");
    await row.getByRole("button", { name: "결론 내기" }).click();
    await admin.getByLabel("의심 거래로 확정해요").check();
    await admin.getByLabel("처리 메모").fill("본인이 보낸 적 없다고 함");
    await admin.getByRole("button", { name: "결론 저장" }).click();
    // 저장이 끝나야 창이 닫힌다. 그 전에는 사람도 뒤의 목록을 만질 수 없다.
    await expect(admin.getByRole("dialog")).toHaveCount(0);
    await admin.getByLabel("처리 상태").selectOption("CONFIRMED");
    await expect(row).toContainText("본인이 보낸 적 없다고 함");
    await expect(row.getByRole("button")).toHaveCount(0);
    expect(accountRow(accountId)).toMatch(/^ACTIVE/);

    // 이어서 그 계좌를 정지할 수 있다.
    await row.getByRole("link", { name: from }).click();
    await expect(admin.getByRole("button", { name: "계좌 정지" })).toBeVisible();
  });

  test("체험은 가린 값만 보고 아무것도 바꾸지 못한다", async ({ page, browser }) => {
    const { name, from, accountId } = await newCustomer(browser);
    await page.goto("/admin/customers");
    await page.waitForURL("**/admin/login?next=%2Fadmin%2Fcustomers");
    await page.getByRole("button", { name: "체험으로 둘러보기" }).click();
    await page.waitForURL("**/admin/customers");
    await expect(page.getByText(/체험 중이에요/)).toBeVisible();
    await expect(page.getByLabel("검색어")).toHaveCount(0);
    await expect(page.getByRole("link", { name: "운영자", exact: true })).toHaveCount(0);

    await page.getByRole("row").nth(1).getByRole("link").click();
    await expect(page.getByText("테**").first()).toBeVisible();
    await page.goto(`/admin/accounts/${accountId}`);
    await expect(page.getByRole("heading", { name: `계좌 ***${from.slice(-4)}` })).toBeVisible();
    await expect(page.getByText("20,000,000원").first()).toBeVisible();
    await expect(page.getByRole("button", { name: "계좌 정지" })).toHaveCount(0);
    const html = await page.content();
    expect(html).not.toContain(name);
    expect(html).not.toContain(from);

    await page.getByRole("link", { name: "이상거래" }).click();
    await expect(page.getByRole("button", { name: "맡기" })).toHaveCount(0);
  });

  test("한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다", async ({ browser }) => {
    const { page } = await newCustomer(browser);
    await adminLogin(page, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
    await page.goto("/");
    await expect(page.getByText("입출금통장").first()).toBeVisible();

    await page.goto("/admin/releases?status=PENDING");
    await page.getByRole("button", { name: "로그아웃" }).click();
    await page.waitForURL("**/admin/login");
    await page.goto("/");
    await expect(page.getByText("입출금통장").first()).toBeVisible();

    await adminLogin(page, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
    await page.goto("/menu");
    await page.getByRole("button", { name: "로그아웃" }).click();
    await page.waitForURL("**/login");
    await page.goto("/admin");
    await expect(page.getByText(`${FIRST_ADMIN.loginId} ·`)).toBeVisible();

    // 쿠키가 사라지면(30분 만료와 같다) 로그인한 뒤 보던 화면으로 돌아온다.
    await page.context().clearCookies({ name: "operator_token" });
    await page.goto("/admin/releases?status=PENDING");
    await page.waitForURL(/\/admin\/login\?next=/);
    await page.getByLabel("운영자 아이디").fill(FIRST_ADMIN.loginId);
    await page.getByLabel("비밀번호").fill(FIRST_ADMIN.password);
    await page.getByRole("button", { name: "로그인", exact: true }).click();
    await page.waitForURL("**/admin/releases?status=PENDING");
  });
});
