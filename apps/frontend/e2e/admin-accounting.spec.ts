import { test, expect, type Browser, type Page } from "@playwright/test";
import {
  FIRST_ADMIN,
  YESTERDAY,
  accountIdByAccountNumber,
  adminLogin,
  depositToPrimary,
  enterAmount,
  moveTransactionsToYesterday,
  openNewAccount,
  primaryAccountNumber,
  queryLocalDb,
  restartBooksYesterday,
  runAccountingRepair,
  runBatch,
  signUp,
} from "./helpers";

async function newPerson(browser: Browser): Promise<Page> {
  return (await browser.newContext()).newPage();
}

async function adminPage(browser: Browser) {
  const admin = await newPerson(browser);
  await adminLogin(admin, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
  return admin;
}

// 성공한 기준일은 다시 돌지 않는다. 시험을 되풀이할 수 있게 다른 값을 하나 더한다.
const closeYesterday = () =>
  runBatch("dailyClosingJob", `runDate=${YESTERDAY}`, `attempt=${Date.now()}`);

const openClosings = (admin: Page) =>
  admin
    .getByRole("navigation", { name: "어드민 메뉴" })
    .getByRole("link", { name: "일마감", exact: true })
    .click();

const yesterdayRow = (admin: Page) =>
  admin
    .getByRole("table", { name: "일마감" })
    .getByRole("row")
    .filter({ has: admin.getByRole("link", { name: YESTERDAY, exact: true }) });

const transactionRow = (admin: Page, table: string, transactionId: string) =>
  admin
    .getByRole("table", { name: table })
    .getByRole("row")
    .filter({ has: admin.getByRole("cell", { name: transactionId, exact: true }) });

test.describe("일마감", () => {
  test.setTimeout(150_000);
  test.beforeEach(() => restartBooksYesterday());

  test("고객의 입금·출금·가입이 마감한 날의 계정 내역에 나온다", async ({ browser }) => {
    const customer = await newPerson(browser);
    await signUp(customer);
    await openNewAccount(customer);
    const account = await primaryAccountNumber(customer);
    const accountId = accountIdByAccountNumber(account);
    await depositToPrimary(customer, "50000");

    await customer.getByRole("link", { name: "출금", exact: true }).click();
    await customer.waitForURL(/\/withdraw/);
    await enterAmount(customer, "10000");
    await customer.getByRole("button", { name: "다음" }).click();
    await customer.getByRole("button", { name: "출금하기" }).click();
    await expect(customer.getByText("10,000원이 출금됐어요")).toBeVisible();

    await customer.goto("/products/j-farm/subscribe");
    await customer.getByText("입출금통장").first().click();
    await enterAmount(customer, "20000");
    await customer.getByRole("button", { name: "가입하기" }).click();
    await expect(customer.getByText("가입이 완료됐어요")).toBeVisible();
    await customer.goto(`/accounts/${accountId}/transactions`);
    await expect(customer.getByText("상품 가입").first()).toBeVisible();

    const [deposit, withdrawal, subscription] = moveTransactionsToYesterday(accountId);
    closeYesterday();

    const admin = await adminPage(browser);
    await admin.goto("/admin");
    await expect(admin.getByRole("link", { name: /^일마감\s*정상$/ })).toBeVisible();
    await openClosings(admin);
    await expect(yesterdayRow(admin)).toContainText("마감");
    await yesterdayRow(admin).getByRole("link").click();

    const balances = admin.getByRole("table", { name: "계정별 금액" });
    await balances.getByRole("link", { name: "현금", exact: true }).click();
    await expect(transactionRow(admin, "계정 내역", deposit)).toContainText(/입금.*차변.*50,000원/);
    await expect(transactionRow(admin, "계정 내역", withdrawal)).toContainText(/출금.*대변.*10,000원/);
    await expect(transactionRow(admin, "계정 내역", subscription)).toHaveCount(0);
    await expect(admin.getByRole("main")).not.toContainText(account);

    await admin.getByRole("link", { name: /돌아가기/ }).click();
    await balances.getByRole("link", { name: "정기예금", exact: true }).click();
    await expect(transactionRow(admin, "계정 내역", subscription)).toContainText(
      /상품 가입.*대변.*20,000원/,
    );
  });

  test("은행 쪽 기록이 빠지면 마감이 막히고, 복구한 뒤 이어서 마감한다", async ({ browser }) => {
    const customer = await newPerson(browser);
    await signUp(customer);
    await openNewAccount(customer);
    const accountId = accountIdByAccountNumber(await primaryAccountNumber(customer));
    await depositToPrimary(customer, "30000");
    const [deposit] = moveTransactionsToYesterday(accountId);
    queryLocalDb(`DELETE FROM gl_entries WHERE transaction_id = ${deposit}`);

    const admin = await adminPage(browser);
    try {
      expect(closeYesterday).toThrow();
      await admin.goto("/admin");
      const warning = admin.getByRole("alert").filter({ hasText: "일마감이 막혔어요" });
      await expect(warning).toContainText("배치 작업 1개가 실패했어요.");
      await warning.getByRole("link", { name: "일마감에서 확인하기" }).click();
      await expect(yesterdayRow(admin)).toContainText("막힘");
      await yesterdayRow(admin).getByRole("link").click();
      await expect(
        admin.getByRole("alert").filter({ hasText: "고객 원장과 은행 쪽 기록이 맞지 않는" }),
      ).toBeVisible();
      await expect(transactionRow(admin, "어긋난 거래", deposit)).toContainText(
        /입금.*30,000원.*은행 쪽 기록이 없음/,
      );

      runAccountingRepair();
      closeYesterday();
      await openClosings(admin);
      await expect(yesterdayRow(admin)).not.toContainText("막힘");
      await yesterdayRow(admin).getByRole("link").click();
      await admin
        .getByRole("table", { name: "계정별 금액" })
        .getByRole("link", { name: "현금", exact: true })
        .click();
      await expect(transactionRow(admin, "계정 내역", deposit)).toContainText(/차변.*30,000원/);
    } finally {
      // 중간에 실패해도 다음 시험의 대사가 이 거래 때문에 어긋나지 않게 한다.
      queryLocalDb(`
        INSERT INTO gl_entries (transaction_id, account_code, entry_type, amount, occurred_at)
        SELECT transaction_id, 'CASH', 'DEBIT', amount, occurred_at
        FROM ledger_entries WHERE transaction_id = ${deposit}
        ON CONFLICT DO NOTHING
      `);
    }
  });
});
