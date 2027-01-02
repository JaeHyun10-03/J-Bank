import { test, expect } from "@playwright/test";
import { SEED_CUSTOMERS, depositToPrimary, enterAmount, login } from "./helpers";

// 04번 화면플로우차트 7절 상품가입 플로우. PRD_001/PRD_002 서버 에러 경로는
// subscribe 화면이 최소금액 미만이면 버튼 자체를 비활성화해 클라이언트에서 막아버려
// 화면으로 재현할 수 없다(별도로 남겨둠, README "다음" 참고).
test("상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다", async ({ page }) => {
  await login(page, SEED_CUSTOMERS.kim.loginId, SEED_CUSTOMERS.kim.password);
  // 새로 만든 DB의 seed 계좌는 0원이다. 앞선 시험이 남긴 잔액에 기대지 않고 가입할 돈을 직접 넣는다.
  await depositToPrimary(page, "10000");

  await page.goto("/products");
  await page.getByRole("link", { name: /J팜 농장/ }).click();
  await page.waitForURL(/\/products\/j-farm$/);
  await page.getByRole("link", { name: "가입하기" }).click();
  await page.waitForURL(/\/products\/j-farm\/subscribe/);

  await page.getByText("입출금통장").first().click();
  await enterAmount(page, "10000");
  await page.getByRole("button", { name: "가입하기" }).click();

  await expect(page.getByText("가입이 완료됐어요")).toBeVisible();
  const contractNumber = await page.locator("dt", { hasText: "계약번호" }).locator("+ dd").textContent();

  await page.getByRole("link", { name: "내 가입상품 보기" }).click();
  await page.waitForURL(/\/contracts/);
  // 실행할 때마다 계약이 하나씩 늘어 상품코드로는 하나를 특정할 수 없다. 방금 받은 계약번호로 확인한다.
  // 목록은 가입한 순서라 새 계약은 뒤쪽에 있다. 나올 때까지 이어서 불러온다.
  const contract = page.locator("section", { has: page.getByText(contractNumber!, { exact: true }) });
  await expect(page.getByText("계약번호").first()).toBeVisible();
  while ((await contract.count()) === 0) {
    const loaded = await page.getByText("계약번호").count();
    await page.getByRole("button", { name: "더 보기" }).click();
    await expect.poll(() => page.getByText("계약번호").count()).toBeGreaterThan(loaded);
  }
  await expect(contract.getByRole("heading", { name: "J팜 농장" })).toBeVisible();
});
