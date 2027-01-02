// 일마감 목록·일계표·계정 내역·대사 상세·요약을 세 폭에서 열어 넘침·잘림·대비·누르는 자리를 센다(FE-04·05).
// 로컬 api(8080)와 프론트(3000)가 떠 있어야 한다. 가장 긴 값을 넣으려고 조회 응답만 바꿔치기하고 DB는 건드리지 않는다.
//   SHOTS=<그림을 둘 폴더> node screens.js
const { chromium } = require("playwright");
const B = "http://localhost:3000";
const check=()=>{const c=document.createElement("canvas");c.width=c.height=1;
  const x=c.getContext("2d",{willReadFrequently:true});
 const rgb=v=>{x.clearRect(0,0,1,1);x.fillStyle=v;x.fillRect(0,0,1,1);return [...x.getImageData(0,0,1,1).data]};
 const lum=([r,g,b])=>{const f=v=>{v/=255;return v<=.03928?v/12.92:((v+.055)/1.055)**2.4};return .2126*f(r)+.7152*f(g)+.0722*f(b)};
 const root=document.querySelector("[role=dialog]")||document.querySelector("main")?.parentElement||document.body;
 const w=document.documentElement.clientWidth;
  const res={overflow:document.documentElement.scrollWidth-w,clipped:[],low:[],small:[],n:0,min:99};
 const scope=[...root.querySelectorAll("*")];
 for(const e of scope){const r=e.getBoundingClientRect();if(!r.width||!r.height)continue;
  const st=getComputedStyle(e);if(st.visibility==="hidden"||e.closest(".sr-only"))continue;
  if((r.right>w+1||r.left<-1)&&!e.closest("caption"))res.clipped.push(e.tagName+":"+(e.textContent||"").slice(0,20));
  if(["BUTTON","SELECT","INPUT"].includes(e.tagName)&&e.type!=="radio"&&r.height<43.5)res.small.push(e.tagName+":"+(e.textContent||"").slice(0,15)+r.height);
  const own=[...e.childNodes].some(n=>n.nodeType===3&&n.textContent.trim());if(!own||e.disabled||e.closest(":disabled"))continue;
  if(st.clip!=="auto"&&r.width<=1)continue;
  let p=e,bg=[255,255,255,255];while(p){const b=rgb(getComputedStyle(p).backgroundColor);if(b[3]>250){bg=b;break}p=p.parentElement}
  const a=lum(rgb(st.color)),b=lum(bg);
  const k=(Math.max(a,b)+.05)/(Math.min(a,b)+.05);res.n++;res.min=Math.min(res.min,k);if(k<4.5)res.low.push(k.toFixed(2)+":"+e.textContent.slice(0,20))}
 res.min=+res.min.toFixed(2);return res};
const BIG = "99999999999999999.99";
const ID = "9007199254740991";
const ACCOUNTS = ["CASH", "DEMAND_DEPOSIT", "TRANSFER_CLEARING", "TIME_DEPOSIT", "INTEREST_EXPENSE", "UNPAID_PRINCIPAL", "RETAINED_EARNINGS", "SUSPENSE"];
const closing = (closingId, more) => ({ closingId, type: "DAILY", date: "2027-01-01", status: "CLOSED", periodStart: "2026-12-31T15:00:00Z", periodEnd: "2027-01-01T15:00:00Z", blockedReason: null, mismatchCount: 0, lateEntryCount: 1234567, finishedAt: "2027-01-02T00:05:00Z", ...more });
const closed = closing("2");
const blocked = closing("3", { status: "BLOCKED", blockedReason: "MISMATCHED_ENTRIES", mismatchCount: 1234567, lateEntryCount: 0 });
const opening = closing("1", { type: "OPENING", periodStart: null, lateEntryCount: 0 });
const balances = ACCOUNTS.map((account) => ({ account, increasesOn: "CREDIT", openingBalance: BIG, debitTotal: BIG, creditTotal: BIG, closingBalance: "-" + BIG, lateDebit: "0", lateCredit: "0" }));
const detail = (of, more) => ({ closing: of, balances, mismatches: [], lateEntries: [], ...more });
const entry = (i) => ({ entryId: String(i), occurredAt: "2027-01-01T01:00:00Z", transactionId: ID, transactionType: "MATURITY_PRINCIPAL", entryType: "DEBIT", amount: BIG, late: i % 2 === 0 });
const ANSWERS = [
  [/daily-closings\/\d+\/accounts\//, () => ({ content: [1, 2, 3].map(entry), nextCursor: "next" })],
  [/daily-closings\/1$/, () => detail(opening)],
  [/daily-closings\/2$/, () => detail(closed, { lateEntries: [1, 2].map((i) => ({ account: "TRANSFER_CLEARING", transactionId: ID + i, entryType: "DEBIT", amount: BIG, occurredAt: "2026-12-31T14:59:59Z" })) })],
  [/daily-closings\/3$/, () => detail(blocked, { mismatches: ["TRANSFER_WITHOUT_CREDIT", "TRANSFER_CREDIT_NOT_MARKED"].map((reason, i) => ({ transactionId: ID + i, transactionType: "TRANSFER", amount: BIG, reason })) })],
  [/daily-closings(\?|$)/, () => ({ content: [blocked, closed, opening], nextCursor: "next" })],
  [/reconciliations\/\d+$/, () => ({
    result: { reconciliationId: "1", finishedAt: "2027-01-02T00:05:00Z", problem: true, checkedAccounts: 1234567, mismatchedAccounts: 0, transferDebitTotal: BIG, transferCreditTotal: BIG, unappliedCreditTotal: "0", transferBalanced: true, staleCreditCount: 0 },
    mismatches: [],
    generalLedger: { debitTotal: BIG, creditTotal: "0", balanced: false, timeDepositBalance: BIG, activeContractTotal: BIG, timeDepositMatched: true, closedDepositBalance: BIG, closedLedgerTotal: "0", closedDepositMatched: false, pendingLateEntryCount: 1234567 },
  })],
  [/admin\/summary$/, () => ({ openSuspiciousTransactions: 1, pendingReleaseRequests: 1, suspendedAccounts: 1, failedBatchJobs: 5, reconciliation: "PROBLEM", dailyClosing: "BLOCKED" })],
];
(async () => {
  const results = [], errors = [], missed = new Set(ANSWERS.map(([url]) => String(url)));
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM || undefined });
  try {
    const page = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    page.on("console", (m) => m.type() === "error" && errors.push(m.text().slice(0, 150)));
    await page.goto(B + "/admin/login");
    await page.getByLabel("운영자 아이디").fill(process.env.OPERATOR ?? "e2e-admin");
    await page.getByLabel("비밀번호").fill(process.env.PASSWORD ?? "e2e-admin-password-1234");
    await page.keyboard.press("Enter");
    await page.getByRole("button", { name: "로그아웃" }).waitFor();
    for (const [url, answer] of ANSWERS) {
      await page.route((u) => u.pathname.startsWith("/api/") && url.test(u.pathname), (route) => {
        missed.delete(String(url));
        const origin = route.request().headers().origin;
        return route.fulfill({ json: { success: true, data: answer() }, headers: origin ? { "access-control-allow-origin": origin, "access-control-allow-credentials": "true" } : {} });
      });
    }
    const pages = [
      ["요약(막힘)", "/admin", "일마감이 막혔어요"], ["일마감 목록", "/admin/accounting", "기초잔액 ("],
      ["일계표(늦은 기록)", "/admin/accounting/2", "앞 마감을 바꾸지 않고"], ["일계표(막힘)", "/admin/accounting/3", "반영 표시가 없음"],
      ["기초잔액", "/admin/accounting/1", "회계 기록을 시작한"], ["계정 내역", "/admin/accounting/2/accounts/DEMAND_DEPOSIT", "늦게 들어옴"],
      ["대사 상세", "/admin/batch/reconciliations/1", "다음 마감에 들어가므로"],
    ];
    for (const width of [1440, 768, 375]) {
      for (const [name, path, text] of pages) {
        await page.setViewportSize({ width, height: 900 });
        await page.goto(B + path);
        await page.getByText(text).first().waitFor();
        await page.waitForTimeout(100);
        results.push([name, width, await page.evaluate(check)]);
        if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${width}.png`, fullPage: true });
      }
    }
    // 키보드만으로 목록 → 일계표 → 계정 내역으로 간다.
    await page.setViewportSize({ width: 1440, height: 900 });
    await page.goto(B + "/admin/accounting");
    await page.getByText("기초잔액 (").waitFor();
    const go = async (name, url) => {
      for (let i = 0; i < 60; i++) {
        await page.keyboard.press("Tab");
        const now = await page.evaluate(() => ({ text: document.activeElement?.textContent, outline: getComputedStyle(document.activeElement).outlineStyle }));
        if (now.text !== name) continue;
        await page.keyboard.press("Enter");
        await page.waitForURL(url);
        return now.outline;
      }
      throw new Error(`${name}에 키보드로 갈 수 없음`);
    };
    const first = await go("2027-01-01", /accounting\/3$/);
    await page.goto(B + "/admin/accounting/2");
    await page.getByRole("link", { name: "현금", exact: true }).waitFor();
    console.log(`키보드: 목록 → 일계표(초점 ${first}) → 계정 내역(초점 ${await go("현금", /accounts\/CASH$/)})`);
  } finally {
    await browser.close();
  }
  console.log("| 화면 | 폭 | 가로 넘침(px) | 잘린 요소 | 가장 낮은 대비(글자 수) | 4.5 미만 | 44px 미만 |\n| --- | --- | --- | --- | --- | --- | --- |");
  for (const [name, width, r] of results) {
    console.log(`| ${name} | ${width} | ${r.overflow} | ${r.clipped.length} | ${r.min} (${r.n}) | ${r.low.length} | ${r.small.length} |`, [...r.clipped.slice(0, 3), ...r.low.slice(0, 3), ...r.small.slice(0, 3)].join("; "));
  }
  console.log("콘솔 오류", errors.length, [...new Set(errors)].slice(0, 5), "쓰이지 않은 응답", [...missed]);
})().catch((e) => { console.error(e); process.exit(1); });
