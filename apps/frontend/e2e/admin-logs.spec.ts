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
  runBatch,
  signUp,
} from "./helpers";

// 로그가 실제 수집 경로(컨테이너 → alloy → Loki)를 지나므로 api를 컨테이너로 띄우고 observability 프로필을
// 켜야 한다: docker compose --profile core --profile api --profile observability up -d
async function newPerson(browser: Browser): Promise<Page> {
  return (await browser.newContext()).newPage();
}

async function adminPage(browser: Browser) {
  const admin = await newPerson(browser);
  await adminLogin(admin, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
  return admin;
}

const menu = (page: Page, name: string) =>
  page.getByRole("navigation", { name: "어드민 메뉴" }).getByRole("link", { name, exact: true });

/** 배치의 기준일은 KST 날짜다. */
const today = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(new Date());

test.describe("어드민 로그와 배치", () => {
  test.setTimeout(120_000);

  test("감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다", async ({ browser }) => {
    const customer = await newPerson(browser);
    const { name } = await signUp(customer);
    await openNewAccount(customer);
    const from = await primaryAccountNumber(customer);
    const to = await openNewAccount(customer);
    await depositToPrimary(customer, "50000");
    await customer.goto(`/accounts/${accountIdByAccountNumber(from)}/transfer`);
    await enterRecipient(customer, to, name);
    await enterAmount(customer, "10000");
    await customer.getByRole("button", { name: "다음" }).click();
    await customer.getByRole("button", { name: "보내기" }).click();
    await expect(customer.getByText("보냈어요")).toBeVisible();
    const requestId = queryLocalDb(
      `SELECT request_id FROM audit_log WHERE event_type = 'TRANSFER_COMPLETED' ORDER BY log_id DESC LIMIT 1`,
    );

    const admin = await adminPage(browser);
    await menu(admin, "감사로그").click();
    await admin.getByLabel("요청 번호").fill(requestId);
    await admin.getByRole("button", { name: "조회", exact: true }).click();
    await admin.getByRole("link", { name: requestId }).first().click();
    await admin.waitForURL(/\/admin\/server-logs\?/);

    const lines = admin.getByRole("list", { name: "로그" }).getByRole("listitem");
    // 로그는 몇 초 늦게 모인다.
    await expect(async () => {
      await admin.getByRole("button", { name: "검색", exact: true }).click();
      await expect(lines.filter({ hasText: "요청 기록" })).toHaveCount(1, { timeout: 2_000 });
    }).toPass({ timeout: 30_000 });
    await expect(lines.first()).toContainText(/POST \/api\/v1\/transfers 20[01] \d+ms/);
    await expect(admin.getByRole("list", { name: "로그" })).not.toContainText(from);

    await menu(admin, "감사로그").click();
    await admin.getByLabel("한 일").selectOption("PERSONAL_DATA_VIEWED");
    await admin.getByRole("button", { name: "조회", exact: true }).click();
    await expect(admin.getByRole("row").nth(1)).toContainText("서버 로그");
  });

  test("장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다", async ({ browser }) => {
    const customer = await newPerson(browser);
    await signUp(customer);
    await openNewAccount(customer);
    const accountId = accountIdByAccountNumber(await primaryAccountNumber(customer));
    const admin = await adminPage(browser);

    queryLocalDb(
      `UPDATE accounts SET current_balance_cache = current_balance_cache + 70 WHERE account_id = ${accountId}`,
    );
    try {
      runBatch("ledgerReconciliationJob");
      await admin.goto("/admin");
      await admin
        .getByRole("alert")
        .filter({ hasText: "원장 대사에서 맞지 않는 값이 나왔어요." })
        .getByRole("link")
        .click();
      const results = admin.getByRole("table", { name: "원장 대사 결과" });
      await expect(results.getByRole("row").nth(1)).toContainText("확인 필요");
      await results.getByRole("row").nth(1).getByRole("link").click();
      const mismatch = admin
        .getByRole("table", { name: "어긋난 계좌" })
        .getByRole("row")
        .filter({ has: admin.getByRole("link", { name: accountId, exact: true }) });
      await expect(mismatch).toContainText("70원");
    } finally {
      queryLocalDb(
        `UPDATE accounts SET current_balance_cache = current_balance_cache - 70 WHERE account_id = ${accountId}`,
      );
    }

    // 금방 끝나고 지워진 배치 컨테이너의 로그도 남는다.
    await menu(admin, "서버 로그").click();
    await admin.getByLabel("종류").selectOption("BATCH");
    await admin.getByLabel("검색어").fill("ledgerReconciliationJob");
    await expect(async () => {
      await admin.getByRole("button", { name: "검색", exact: true }).click();
      await expect(
        admin.getByRole("list", { name: "로그" }).getByRole("listitem").first(),
      ).toBeVisible({ timeout: 2_000 });
    }).toPass({ timeout: 30_000 });

    runBatch("ledgerReconciliationJob");
    await admin.goto("/admin/batch");
    await expect(
      admin.getByRole("table", { name: "원장 대사 결과" }).getByRole("row").nth(1),
    ).toContainText("정상");
  });

  test("하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다", async ({ browser }) => {
    const customer = await newPerson(browser);
    const { name } = await signUp(customer);
    await openNewAccount(customer);
    const account = await primaryAccountNumber(customer);
    await depositToPrimary(customer, "12000000");
    // 같은 기준일로 끝난 실행은 다시 돌지 않는다. 시험을 되풀이할 수 있게 다른 값을 하나 더한다.
    runBatch("ctrDetectionJob", `runDate=${today}`, `attempt=${Date.now()}`);

    const admin = await adminPage(browser);
    await menu(admin, "고액현금거래").click();
    const row = admin.getByRole("row").filter({ hasText: account });
    await expect(row).toContainText(name);
    await expect(row).toContainText("12,000,000원");

    const demo = await newPerson(browser);
    await demo.goto("/admin/login");
    await demo.getByRole("button", { name: /체험/ }).click();
    await menu(demo, "고액현금거래").click();
    await expect(demo.getByRole("row").nth(1)).toContainText("*");
    await expect(demo.getByRole("main")).not.toContainText(account);
    await expect(demo.getByRole("main")).not.toContainText(name);
    await expect(menu(demo, "서버 로그")).toHaveCount(0);
    await demo.goto("/admin/server-logs");
    await expect(demo.getByText("체험 계정으로는 서버 로그를 볼 수 없어요.")).toBeVisible();
  });
});
