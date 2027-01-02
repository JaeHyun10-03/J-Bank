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
  runBatch,
  signUp,
} from "./helpers";

async function newPerson(browser: Browser): Promise<Page> {
  return (await browser.newContext()).newPage();
}

/** 금액을 넣고 가입하기를 누르기 직전까지 간다. */
async function fillSubscription(page: Page, accountNumber: string, amount: string) {
  await page.goto("/products/j-farm/subscribe");
  await page.getByRole("button", { name: new RegExp(accountNumber) }).click();
  await enterAmount(page, amount);
  return page.getByRole("button", { name: "가입하기" });
}

/** 고객의 하나뿐인 계약. 둘 이상이면 실패한다. */
function onlyContractOf(accountId: string): string {
  const ids = queryLocalDb(
    `SELECT contract_id FROM product_contracts WHERE account_id = ${accountId}`,
  ).split("\n");
  expect(ids).toHaveLength(1);
  return ids[0];
}

/** 이자가 생기도록 가입일과 만기일을 함께 앞당긴다. */
function subscribedDaysAgo(contractId: string, days: number) {
  queryLocalDb(`
    UPDATE product_contracts SET subscribed_at = subscribed_at - interval '${days} days',
      maturity_at = maturity_at - interval '${days} days' WHERE contract_id = ${contractId}
  `);
}

test.describe("예금의 지급", () => {
  test.setTimeout(150_000);

  test("응답이 끊긴 가입을 다시 눌러도 계약은 하나이고, 중도해지한 돈과 세금이 장부에 남는다", async ({
    browser,
  }) => {
    restartBooksYesterday();
    const customer = await newPerson(browser);
    await signUp(customer);
    await openNewAccount(customer);
    const account = await primaryAccountNumber(customer);
    const accountId = accountIdByAccountNumber(account);
    await depositToPrimary(customer, "2000000");

    // 서버는 처리했지만 응답이 화면에 닿지 않은 상황.
    let dropped = false;
    await customer.route("**/products/j-farm/subscriptions", async (route) => {
      if (dropped) return route.continue();
      dropped = true;
      await route.fetch();
      await route.abort();
    });
    const subscribe = await fillSubscription(customer, account, "1000000");
    await subscribe.click();
    await expect(customer.getByText(/처리 결과를 확인하지 못했습니다/)).toBeVisible();
    await subscribe.click();
    await expect(customer.getByText("가입이 완료됐어요")).toBeVisible();
    await expect(customer.getByText(/한 번만 처리했어요/)).toBeVisible();
    const contractId = onlyContractOf(accountId);

    subscribedDaysAgo(contractId, 200);
    await customer.goto("/contracts");
    await expect(customer.getByText("1,025,380원")).toBeVisible();
    await customer.getByRole("link", { name: "중도해지" }).click();
    await expect(customer.getByText("1,008,353원")).toBeVisible();
    await expect(customer.getByText("200일")).toBeVisible();
    await customer.getByRole("button", { name: "중도해지하기" }).click();
    await customer.getByRole("button", { name: "해지할게요" }).click();
    await expect(customer.getByText("중도해지가 끝났어요")).toBeVisible();

    await customer.getByRole("link", { name: "내 가입상품 보기" }).click();
    await expect(customer.getByText("1,510원")).toBeVisible();
    await expect(customer.getByRole("link", { name: "중도해지" })).toHaveCount(0);
    await customer.goto("/");
    await expect(customer.getByText("2,008,353원")).toBeVisible();
    await customer.goto(`/accounts/${accountId}/transactions`);
    await expect(customer.getByText("중도해지 원금", { exact: true })).toBeVisible();
    await expect(customer.getByText("+8,353원")).toBeVisible();

    const transactionIds = moveTransactionsToYesterday(accountId);
    expect(transactionIds).toHaveLength(4);
    runBatch("dailyClosingJob", `runDate=${YESTERDAY}`, `attempt=${Date.now()}`);

    const admin = await newPerson(browser);
    await adminLogin(admin, FIRST_ADMIN.loginId, FIRST_ADMIN.password);
    await admin.goto("/admin/accounting");
    const row = admin
      .getByRole("table", { name: "일마감" })
      .getByRole("row")
      .filter({ has: admin.getByRole("link", { name: YESTERDAY, exact: true }) });
    await expect(row).toContainText("마감");
    await expect(row).not.toContainText("막힘");
    await row.getByRole("link").click();
    await admin
      .getByRole("table", { name: "계정별 금액" })
      .getByRole("link", { name: "세금 예수금", exact: true })
      .click();
    await expect(
      admin
        .getByRole("table", { name: "계정 내역" })
        .getByRole("row")
        .filter({ has: admin.getByRole("cell", { name: transactionIds[3], exact: true }) }),
    ).toContainText(/이자.*대변.*1,510원/);
  });

  test("가입 계좌가 해지돼 받지 못한 만기 금액을 다른 내 계좌로 받는다", async ({ browser }) => {
    const customer = await newPerson(browser);
    await signUp(customer);
    await openNewAccount(customer);
    const closed = await primaryAccountNumber(customer);
    const closedId = accountIdByAccountNumber(closed);
    await depositToPrimary(customer, "1000000");
    await (await fillSubscription(customer, closed, "1000000")).click();
    await expect(customer.getByText("가입이 완료됐어요")).toBeVisible();
    const receiver = await openNewAccount(customer);

    // 지금은 계약이 있는 계좌를 해지할 수 없다. 그 확인이 없던 때에 해지된 계좌를 만든다.
    const contractId = onlyContractOf(closedId);
    queryLocalDb(`UPDATE accounts SET status = 'CLOSED' WHERE account_id = ${closedId}`);
    await customer.goto("/contracts");
    await expect(customer.getByText(/만기일부터 이 화면에서 다른 내 계좌로/)).toBeVisible();

    subscribedDaysAgo(contractId, 366);
    await customer.reload();
    const notice = customer.getByRole("region", { name: "받지 못한 돈" });
    await expect(notice).toContainText("1,025,380원");
    await notice.getByRole("link", { name: "받을 계좌 고르기" }).click();
    await expect(customer.getByRole("button", { name: new RegExp(closed) })).toHaveCount(0);
    await customer.getByRole("button", { name: new RegExp(receiver) }).click();
    await customer.getByRole("button", { name: "받을게요" }).click();
    await expect(customer.getByText("받지 못한 돈을 넣어드렸어요")).toBeVisible();

    await customer.getByRole("button", { name: "홈으로" }).click();
    await expect(customer.getByText(`입출금통장 ${receiver}`)).toBeVisible();
    await expect(customer.getByText("1,025,380원")).toBeVisible();
    await customer.goto("/contracts");
    await expect(customer.getByText("받은 금액")).toBeVisible();
    await expect(notice).toHaveCount(0);
  });
});
