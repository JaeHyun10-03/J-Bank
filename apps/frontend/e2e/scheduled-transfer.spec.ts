import { test, expect, type Page } from "@playwright/test";
import {
  SEED_CUSTOMERS,
  accountIdByAccountNumber,
  accountNumberByLoginId,
  enterAmount,
  enterRecipient,
  openNewAccount,
  queryLocalDb,
  shownOtpCode,
  signUp,
} from "./helpers";

// 예약·자동이체: 등록 → 실행 → 결과 → 취소, 고액 인증, 진행 중이면 해지 거절.
// 실행은 백엔드의 jbank.scheduled-transfer.worker.enabled가 켜져 있어야 한다(local 기본값은 켜짐).
const LEE = SEED_CUSTOMERS.lee;

/** 등록 화면을 확인 단계까지 채운다. */
async function fillSchedule(page: Page, from: string, to: string, amount: string, monthly: boolean) {
  await page.goto("/scheduled-transfers/new");
  await page.getByRole("button", { name: new RegExp(from) }).click();
  await enterRecipient(page, to, LEE.name);
  await enterAmount(page, amount);
  await page.getByRole("button", { name: "다음" }).click();
  if (monthly) await page.getByRole("radio", { name: "매달" }).click();
  await page.getByRole("button", { name: "다음" }).click();
  await expect(page.getByText(/서버가 꺼진 날이면 다음 운영일에 보내요/)).toBeVisible();
}

async function deposit(page: Page, accountId: string, amount: string) {
  await page.goto(`/accounts/${accountId}/deposit`);
  await enterAmount(page, amount);
  await page.getByRole("button", { name: "다음" }).click();
  await page.getByRole("button", { name: "입금하기" }).click();
  await expect(page.getByText("입금됐어요")).toBeVisible();
}

/** 이 시험이 만든 예약만 찾도록 새로 연 출금 계좌로 고른다. */
function latestScheduleId(accountId: string): string {
  return queryLocalDb(
    `SELECT max(scheduled_transfer_id) FROM scheduled_transfers WHERE from_account_id = ${accountId}`,
  );
}

async function cancelSchedule(page: Page, id: string) {
  await page.goto(`/scheduled-transfers/${id}`);
  await page.getByRole("button", { name: "예약 취소하기" }).click();
  await page.getByRole("button", { name: "취소할게요" }).click();
  await expect(page.getByText("취소됨", { exact: true })).toBeVisible();
}

test.describe("예약·자동이체", () => {
  let accountNumber: string;
  let accountId: string;
  let leeAccountNumber: string;

  test.beforeEach(async ({ page }) => {
    leeAccountNumber = accountNumberByLoginId(LEE.loginId);
    // 예금주 조회 횟수, 예약 20건, 계좌 목록이 앞선 실행과 섞이지 않게 매번 새 고객으로 시작한다.
    await signUp(page);
    accountNumber = await openNewAccount(page);
    accountId = accountIdByAccountNumber(accountNumber);
  });

  // 시험이 도중에 실패해도 만든 예약이 로컬 DB에서 계속 실행되지 않게 취소한다.
  test.afterEach(async ({ page }) => {
    if (!accountId) return;
    const left = queryLocalDb(
      `SELECT coalesce(string_agg(scheduled_transfer_id::text, ','), '') FROM scheduled_transfers WHERE from_account_id = ${accountId} AND status IN ('ACTIVE', 'PENDING_OTP')`,
    );
    for (const id of left.split(",").filter(Boolean)) await cancelSchedule(page, id);
  });

  test("등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다", async ({ page }) => {
    const hourInSeoul = (new Date().getUTCHours() + 9) % 24;
    test.skip(hourInSeoul < 9, "예약은 09:00(한국 시간)부터 실행된다");
    test.setTimeout(180_000);

    await deposit(page, accountId, "30000");
    await fillSchedule(page, accountNumber, leeAccountNumber, "7000", true);
    await page.getByRole("button", { name: "등록하기" }).click();
    await expect(page.getByText(/보내도록 등록했어요/)).toBeVisible();
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByRole("link", { name: /이서연님에게 7,000원/ }).first()).toBeVisible();

    // 등록은 내일부터라 로컬 DB의 예정일을 어제로 바꾼다. 운영 코드에는 날짜를 바꾸는 기능이 없다.
    const id = latestScheduleId(accountId);
    queryLocalDb(
      `UPDATE scheduled_transfers SET next_due_date = (now() AT TIME ZONE 'Asia/Seoul')::date - 1, next_run_at = now() - interval '1 day' WHERE scheduled_transfer_id = ${id}`,
    );
    await expect
      .poll(
        () =>
          queryLocalDb(
            `SELECT count(*) FROM scheduled_transfer_runs WHERE scheduled_transfer_id = ${id} AND status = 'SUCCEEDED'`,
          ),
        { timeout: 120_000, intervals: [3_000] },
      )
      .toBe("1");

    await page.goto(`/scheduled-transfers/${id}`);
    await expect(page.getByText("보냄", { exact: true })).toBeVisible();
    await expect(page.getByText(/실제로 보낸 시각/)).toBeVisible();
    // 다음 회차가 남아 있어 계속 진행 중이다.
    await expect(page.getByText("다음 실행일")).toBeVisible();
    expect(
      queryLocalDb(
        `SELECT current_balance_cache::bigint FROM accounts WHERE account_id = ${accountId}`,
      ),
    ).toBe("23000");
    await page.goto(`/accounts/${accountId}/transactions`);
    await expect(page.locator("li").first()).toContainText("-7,000원");

    await cancelSchedule(page, id);
    expect(
      queryLocalDb(`SELECT status FROM scheduled_transfers WHERE scheduled_transfer_id = ${id}`),
    ).toBe("CANCELLED");
  });

  test("1천만 원을 넘으면 인증해야 시작된다", async ({ page }) => {
    await fillSchedule(page, accountNumber, leeAccountNumber, "11000000", false);
    await page.getByRole("button", { name: "등록하기" }).click();
    const code = await shownOtpCode(page);
    const status = () =>
      queryLocalDb(
        `SELECT status FROM scheduled_transfers WHERE scheduled_transfer_id = ${latestScheduleId(accountId)}`,
      );
    expect(status()).toBe("PENDING_OTP");
    await page.getByLabel("인증번호").fill(code);
    await page.getByRole("button", { name: "확인" }).click();
    await expect(page.getByText(/보내도록 등록했어요/)).toBeVisible();
    expect(status()).toBe("ACTIVE");
  });

  test("진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다", async ({ page }) => {
    await fillSchedule(page, accountNumber, leeAccountNumber, "1000", false);
    // 두 번 눌러도 예약은 하나만 생긴다.
    await page.getByRole("button", { name: "등록하기" }).dblclick();
    await expect(page.getByText(/보내도록 등록했어요/)).toBeVisible();
    expect(
      queryLocalDb(
        `SELECT count(*) FROM scheduled_transfers WHERE from_account_id = ${accountId}`,
      ),
    ).toBe("1");

    const close = async () => {
      await page.goto(`/accounts/${accountId}/close`);
      await page.getByRole("button", { name: "계좌해지" }).click();
      await page.getByRole("button", { name: "해지할게요" }).click();
    };
    await close();
    await expect(page.getByText(/진행 중인 예약·자동이체가 있습니다/)).toBeVisible();
    await expect(page.getByRole("link", { name: "예약·자동이체 보기" })).toBeVisible();

    await cancelSchedule(page, latestScheduleId(accountId));
    await close();
    await expect(page.getByText("계좌해지 완료")).toBeVisible();
  });
});
