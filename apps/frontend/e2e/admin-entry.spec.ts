import { expect, test } from "@playwright/test";

const LINK = { name: /어드민 둘러보기/ };

test("넓은 화면의 여백에서 어드민을 새 탭으로 연다", async ({ page }) => {
  // 안내가 보이기 시작하는 너비. 고객 화면을 가리거나 화면 밖으로 나가지 않아야 한다.
  await page.setViewportSize({ width: 1024, height: 768 });
  await page.goto("/welcome");
  const entry = page.getByRole("complementary", { name: "어드민 안내" });
  const box = (await entry.boundingBox())!;
  const start = (await page.getByRole("link", { name: "제이뱅크 시작하기" }).boundingBox())!;
  expect(box.x).toBeGreaterThan(start.x + start.width);
  expect(box.x + box.width).toBeLessThanOrEqual(1024);

  const opened = page.waitForEvent("popup");
  await page.getByRole("link", LINK).click();
  const admin = await opened;
  await expect(admin).toHaveURL(/\/admin\/login$/);
  await expect(admin.getByRole("button", { name: "체험으로 둘러보기" })).toBeVisible();
  // 하던 화면은 그대로 남는다.
  await expect(page).toHaveURL(/\/welcome$/);
  // 어드민 안에는 다시 안내하지 않는다.
  await expect(admin.getByRole("link", LINK)).toHaveCount(0);
});

test("여백이 없는 화면에는 보이지 않는다", async ({ page }) => {
  for (const width of [390, 1023]) {
    await page.setViewportSize({ width, height: 800 });
    await page.goto("/welcome");
    await expect(page.getByRole("link", { name: "제이뱅크 시작하기" })).toBeVisible();
    await expect(page.getByRole("link", LINK)).toBeHidden();
  }
});
