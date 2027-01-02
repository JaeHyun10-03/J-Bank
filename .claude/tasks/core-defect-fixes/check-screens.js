// 송금 입력·인증번호 화면을 390px 폭, 글자 200%, 키보드만으로 확인한다(FE-04·05).
// 실행 전 필요: 백엔드(local,seed + JBANK_TRANSFER_OTP_DEMO_EXPOSE=true)와 프론트(:3000), kim01 계좌의 잔액 1,100만원 이상.
// 실행: node .claude/tasks/core-defect-fixes/check-screens.js [브라우저 경로]
const path = require("node:path");
const { chromium } = require(path.join(__dirname, "../../../apps/frontend/node_modules/@playwright/test"));
const { execSync } = require("node:child_process");

const OUT = path.join(__dirname, "logs");
const BASE = "http://localhost:3000";
const results = [];
const check = (name, ok, detail = "") => {
  results.push(ok);
  console.log(`${ok ? "통과" : "실패"} | ${name}${detail ? ` | ${detail}` : ""}`);
};

/** 화면에 실제로 칠해진 글자색과 배경색의 명암비(WCAG). */
function contrast(el) {
  const canvas = document.createElement("canvas").getContext("2d", { willReadFrequently: true });
  const rgba = (c) => {
    canvas.clearRect(0, 0, 1, 1);
    canvas.fillStyle = c;
    canvas.fillRect(0, 0, 1, 1);
    return [...canvas.getImageData(0, 0, 1, 1).data];
  };
  const lum = ([r, g, b]) =>
    [r, g, b]
      .map((v) => v / 255)
      .map((v) => (v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4))
      .reduce((sum, v, i) => sum + v * [0.2126, 0.7152, 0.0722][i], 0);
  let parent = el;
  while (parent && rgba(getComputedStyle(parent).backgroundColor)[3] < 255) parent = parent.parentElement;
  const a = lum(rgba(getComputedStyle(el).color));
  const b = lum(parent ? rgba(getComputedStyle(parent).backgroundColor) : [255, 255, 255]);
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
}

/** 가로 스크롤이 없고, 스크롤하면 대상이 화면 안에서 다른 요소에 가리지 않는지 본다. */
async function visible(page, name, locators) {
  const overflow = await page.evaluate(
    () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
  );
  check(`${name}: 가로 스크롤 없음`, overflow <= 0, `${overflow}px`);
  for (const [label, locator] of locators) {
    await locator.scrollIntoViewIfNeeded();
    const ok = await locator.evaluate((el) => {
      const r = el.getBoundingClientRect();
      const top = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2);
      return r.left >= 0 && r.right <= innerWidth && !!top && (el.contains(top) || top.contains(el));
    });
    check(`${name}: ${label} 가리지 않음`, ok);
  }
}

/** px로 적힌 글자 크기까지 모두 두 배로 키운다. 브라우저의 글자만 확대와 같은 조건이다. */
const doubleText = (page) =>
  page.evaluate(() => {
    const sizes = [...document.body.querySelectorAll("*")].map((el) => {
      const cs = getComputedStyle(el);
      return [el, parseFloat(cs.fontSize), parseFloat(cs.lineHeight)];
    });
    for (const [el, size, line] of sizes) {
      el.style.fontSize = `${size * 2}px`;
      if (!Number.isNaN(line)) el.style.lineHeight = `${line * 2}px`;
    }
  });

/** 마우스 없이 Tab으로 대상까지 간다. */
async function tabTo(page, locator, label) {
  for (let i = 0; i < 40; i++) {
    if (await locator.evaluate((el) => el === document.activeElement)) return check(`키보드로 ${label} 도달`, true);
    await page.keyboard.press("Tab");
  }
  check(`키보드로 ${label} 도달`, false);
}

(async () => {
  const receiver = execSync(
    `docker exec compose-postgres-1 psql -U jbank -d jbank -tAc "select a.account_number from accounts a join customers c using (customer_id) where c.login_id='lee01' limit 1"`,
  )
    .toString()
    .trim();
  const browser = await chromium.launch({ executablePath: process.argv[2] });
  const page = await browser.newPage({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 });

  await page.goto(`${BASE}/login/id`);
  await page.getByLabel("로그인ID").fill("kim01");
  await page.getByLabel("비밀번호").fill("seed-password-1234");
  await page.getByRole("button", { name: "로그인" }).click();
  await page.waitForURL(`${BASE}/`);
  await page.getByText(/입출금통장 \d{3}-\d{6}-\d/).first().click();
  await page.waitForURL(/\/accounts\/\d+$/);

  await page.goto(`${page.url()}/transfer`);
  const accountInput = page.getByPlaceholder("계좌번호 입력");
  await accountInput.waitFor();
  await page.waitForTimeout(500); // 진입 애니메이션
  await page.keyboard.type(receiver.replace(/\D/g, ""));
  const next = page.getByRole("button", { name: "다음" });
  await visible(page, "송금 입력", [["계좌번호 입력", accountInput], ["다음", next]]);
  await page.screenshot({ path: `${OUT}/transfer-input-390.png` });
  await doubleText(page);
  await visible(page, "송금 입력 200%", [["계좌번호 입력", accountInput], ["다음", next]]);
  await page.screenshot({ path: `${OUT}/transfer-input-390-200pct.png`, fullPage: true });

  await accountInput.focus();
  await page.keyboard.press("Enter");
  await page.getByText("얼마를 보내시겠어요?").waitFor();
  const million = page.getByRole("button", { name: "+100만" });
  await tabTo(page, million, "금액 버튼");
  for (let i = 0; i < 11; i++) await page.keyboard.press("Enter");
  await tabTo(page, next, "다음");
  await page.keyboard.press("Enter");
  await page.waitForURL(/\/confirm$/);
  const send = page.getByRole("button", { name: "보내기", exact: true });
  await tabTo(page, send, "보내기");
  await page.keyboard.press("Enter");
  await page.waitForURL(/\/otp$/);

  const notice = page.getByText(/데모용 인증번호 \d{6}/);
  const guide = page.getByText(/실제 문자는 보내지 않습니다/);
  const otp = page.getByLabel("인증번호", { exact: true });
  const confirm = page.getByRole("button", { name: "확인" });
  await notice.waitFor();
  await page.waitForTimeout(500);
  const targets = [["데모 번호", notice], ["안내", guide], ["인증번호 입력", otp], ["확인", confirm]];
  await visible(page, "인증번호", targets);
  for (const [label, locator] of [["데모 번호", notice], ["안내", guide]]) {
    const ratio = await locator.evaluate(contrast);
    check(`${label} 명암비 4.5:1 이상`, ratio >= 4.5, `${ratio.toFixed(2)}:1`);
  }
  await page.screenshot({ path: `${OUT}/transfer-otp-390.png` });
  await doubleText(page);
  await visible(page, "인증번호 200%", targets);
  await page.screenshot({ path: `${OUT}/transfer-otp-390-200pct.png`, fullPage: true });

  const code = (await notice.textContent()).match(/\d{6}/)[0];
  await otp.focus();
  await page.keyboard.type(code);
  await tabTo(page, confirm, "확인");
  await page.keyboard.press("Enter");
  await page.getByText(/보냈어요/).waitFor({ timeout: 5000 });
  check("키보드만으로 고액 이체 완료", true);

  await browser.close();
  const failed = results.filter((ok) => !ok).length;
  console.log(`합계 ${results.length}건, 실패 ${failed}건`);
  process.exit(failed ? 1 : 0);
})().catch((error) => {
  console.error("실패 | 중단:", error.message);
  process.exit(1);
});
