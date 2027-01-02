// 상품·계약·중도해지·받지 못한 돈 화면을 세 폭에서 열어 넘침·잘림·대비·누르는 자리를 센다(FE-04·05).
// 로컬 api(8080)와 프론트(3000)가 떠 있어야 한다. 12자리 금액을 넣으려고 상품·계약의 응답만 바꿔치기하고 DB는 건드리지 않는다.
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
const BIG = "999999999999.00";
const payout = { contractNumber: "3", payoutType: "EARLY_TERMINATION", principal: BIG, appliedRate: "0.018000", heldDays: 200, grossInterest: BIG, incomeTax: "140000000000.00", localIncomeTax: "14000000000.00", totalAmount: BIG, accountNumber: "110-000001-1", paidAt: "2026-07-21T01:00:00Z" };
const principalOnly = { ...payout, payoutType: "UNPAID", appliedRate: null, heldDays: null, grossInterest: null, incomeTax: null, localIncomeTax: null };
const contract = (contractNumber, more) => ({ contractNumber, productCode: "j-farm", productName: "J팜 농장", status: "ACTIVE", subscriptionAmount: BIG, subscribedAt: "2026-01-02T06:00:00Z", maturityAt: "2027-01-02T06:00:00Z", interestRate: "0.0300", accountNumber: "110-000001-1", accountStatus: "ACTIVE", receivableAmount: BIG, payoutIssue: null, payout: null, ...more });
const unpaid = contract("2", { payoutIssue: "UNPAID", accountStatus: "CLOSED" });
const contracts = [
  contract("1"), unpaid,
  contract("3", { status: "TERMINATED", receivableAmount: null, payout }),
  contract("4", { status: "MATURED", interestRate: null, receivableAmount: null, payout: principalOnly }),
  contract("5", { payoutIssue: "ON_HOLD", receivableAmount: null }),
  contract("6", { accountStatus: "CLOSED" }),
  contract("7", { status: "MATURED", interestRate: null, receivableAmount: null }),
];
const quote = { contractNumber: "1", heldDays: 200, appliedRate: "0.018000", principal: BIG, grossInterest: BIG, incomeTax: "140000000000.00", localIncomeTax: "14000000000.00", totalAmount: "899999999999.00", accountNumber: "110-000001-1", maturityTotalAmount: BIG };
const ANSWERS = [
  [/contracts\/unpaid$/, () => [unpaid]],
  [/customers\/\d+\/contracts$/, () => ({ content: contracts, page: 0, size: 20, totalElements: 40, totalPages: 2 })],
  [/contracts\/1\/termination$/, (method) => (method === "POST" ? payout : quote)],
  [/contracts\/2\/unpaid-payout$/, () => principalOnly],
];
(async () => {
  const results = [], errors = [], missed = new Set(ANSWERS.map(([url]) => String(url)));
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM || undefined });
  try {
    const page = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    page.on("console", (m) => m.type() === "error" && errors.push(m.text().slice(0, 150)));
    await page.goto(B + "/login");
    await page.waitForURL("**/login/id");
    await page.getByLabel("로그인ID").fill("kim01");
    await page.getByLabel("비밀번호").fill("seed-password-1234");
    await page.getByRole("button", { name: "로그인" }).click();
    await page.getByText("입출금통장").first().waitFor();
    for (const [url, answer] of ANSWERS) {
      await page.route((u) => u.pathname.startsWith("/api/") && url.test(u.pathname), (route) => {
        const method = route.request().method(), origin = route.request().headers().origin;
        if (method === "OPTIONS") return route.fallback();
        missed.delete(String(url));
        return route.fulfill({ json: { success: true, data: answer(method) }, headers: origin ? { "access-control-allow-origin": origin, "access-control-allow-credentials": "true" } : {} });
      });
    }
    const button = (name) => page.getByRole("button", { name });
    const receiver = () => page.getByRole("button", { name: /\d{3}-\d{6}-\d/ }).first();
    const pages = [
      ["상품 상세", "/products/j-farm", "15.4%"],
      ["가입 신청", "/products/j-farm/subscribe", "입출금통장"],
      ["내 가입상품", "/contracts", "받지 못한 돈 999,999,999,999원"],
      ["중도해지", "/contracts/1/terminate", "899,999,999,999원"],
      ["중도해지 확인창", "/contracts/1/terminate", "899,999,999,999원", async () => { await button("중도해지하기").click(); await button("해지할게요").waitFor(); }],
      ["중도해지 완료", "/contracts/1/terminate", "899,999,999,999원", async () => { await button("중도해지하기").click(); await button("해지할게요").click(); await page.getByText("중도해지가 끝났어요").waitFor(); }],
      ["받을 계좌 고르기", "/contracts/2/receive", "어느 계좌로"],
      ["받기 확인창", "/contracts/2/receive", "어느 계좌로", async () => { await receiver().click(); await button("받을게요").waitFor(); }],
      ["받기 완료", "/contracts/2/receive", "어느 계좌로", async () => { await receiver().click(); await button("받을게요").click(); await page.getByText("받지 못한 돈을 넣어드렸어요").waitFor(); }],
    ];
    for (const width of [1440, 768, 375]) {
      for (const [name, path, text, act] of pages) {
        await page.setViewportSize({ width, height: 900 });
        await page.goto(B + path);
        await page.getByText(text).first().waitFor();
        if (act) await act();
        await page.waitForTimeout(400);
        results.push([name, width, await page.evaluate(check)]);
        if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${width}.png`, fullPage: true });
      }
    }
    // 키보드만으로 확인창을 열고, 초점이 확인창 안에만 머무는지, 닫으면 제자리로 오는지 본다.
    await page.goto(B + "/contracts/1/terminate");
    await button("중도해지하기").waitFor();
    const active = () => page.evaluate(() => ({ text: document.activeElement?.textContent, outline: getComputedStyle(document.activeElement).outlineStyle, inside: !!document.activeElement?.closest("[role=dialog]") }));
    for (let i = 0; (await active()).text !== "중도해지하기"; i++) {
      if (i > 60) throw new Error("중도해지하기에 키보드로 갈 수 없음");
      await page.keyboard.press("Tab");
    }
    const opener = await active();
    await page.keyboard.press("Enter");
    await button("해지할게요").waitFor();
    let inside = 0;
    for (let i = 0; i < 6; i++) { await page.keyboard.press("Tab"); inside += (await active()).inside; }
    await page.keyboard.press("Escape");
    await button("해지할게요").waitFor({ state: "detached" });
    console.log(`키보드: 버튼 초점 ${opener.outline}, 확인창에서 Tab 6번 중 안에 머문 수 ${inside}, 닫은 뒤 초점 "${(await active()).text}"`);
  } finally {
    await browser.close();
  }
  console.log("| 화면 | 폭 | 가로 넘침(px) | 잘린 요소 | 가장 낮은 대비(글자 수) | 4.5 미만 | 44px 미만 |\n| --- | --- | --- | --- | --- | --- | --- |");
  for (const [name, width, r] of results) {
    console.log(`| ${name} | ${width} | ${r.overflow} | ${r.clipped.length} | ${r.min} (${r.n}) | ${r.low.length} | ${r.small.length} |`, [...r.clipped.slice(0, 3), ...r.low.slice(0, 3), ...r.small.slice(0, 3)].join("; "));
  }
  console.log("콘솔 오류", errors.length, [...new Set(errors)].slice(0, 5), "쓰이지 않은 응답", [...missed]);
})().catch((e) => { console.error(e); process.exit(1); });
