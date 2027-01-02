// 배치 현황·대사 상세·고액현금거래·서버 로그·요약을 세 폭에서 열어 넘침·잘림·대비·누르는 자리를 센다(FE-04·05).
// 로컬 Compose(core·api·observability)와 프론트(3000)가 떠 있어야 한다. 어긋난 대사 한 건과 긴 로그 세 줄을 넣고 대사는 지운다.
//   DB=jbank_e2e SHOTS=<그림을 둘 폴더> node screens.js
const { chromium } = require("playwright");
const { execFileSync } = require("child_process");
const db = (q) => execFileSync("docker", ["exec", "compose-postgres-1", "psql", "-qU", "jbank", "-d", process.env.DB ?? "jbank", "-tAc", q]).toString().trim();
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
(async () => {
  const at = (n) => `${Date.now() - n * 1000}000000`;
  const frames = Array.from({ length: 300 }, (_, i) => `\n\tat com.jbank.verylongpackagename.module${i}.SomeVeryLongServiceNameForTheScreen.run(SomeVeryLongServiceNameForTheScreen.java:${i})`).join("");
  const json = (level, message, extra) => JSON.stringify({ "@timestamp": "x", log: { level, logger: "com.jbank.screens" }, message, traceId: "7b7f9b17-9325-4789-999a-8298d59f95c7", ...extra });
  const body = { streams: [{ stream: { service: "api", container: "compose-api-1" }, values: [
    [at(3), json("ERROR", "화면 확인: 예상하지 못한 오류", { error: { type: "org.springframework.dao.InvalidDataAccessResourceUsageException", stack_trace: "a.B" + frames } })],
    [at(2), json("WARN", "화면 확인: 끊을 곳이 없는 긴 줄 " + "x".repeat(3000))],
    [at(1), json("INFO", "화면 확인: <img src=x onerror=alert(1)> 글자로만 보여야 한다")],
  ] }] };
  const pushed = await fetch("http://localhost:3100/loki/api/v1/push", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  if (!pushed.ok) throw new Error(await pushed.text());
  const account = db("select account_id from accounts order by 1 limit 1");
  const run = db("insert into reconciliation_runs (finished_at, checked_accounts, mismatched_accounts, transfer_debit_total, transfer_credit_total, unapplied_credit_total, transfer_balanced, stale_credit_count) values (now(), 1234567, 1, 99999999999999999.99, 99999999999999998.99, 0, false, 12) returning run_id");
  db(`insert into reconciliation_mismatches values (${run}, ${account}, 1234567890123.00, 1234567890122.00)`);
  const results = [], errors = [];
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM || undefined });
  try {
    const open = async (fill) => {
      const page = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
      page.on("console", (m) => m.type() === "error" && errors.push(m.text().slice(0, 150)));
      page.on("dialog", () => errors.push("로그 속 HTML이 실행됨"));
      await page.goto(B + "/admin/login");
      await fill(page);
      await page.getByRole("button", { name: "로그아웃" }).waitFor();
      return page;
    };
    const admin = await open(async (p) => {
      await p.getByLabel("운영자 아이디").fill(process.env.OPERATOR ?? "e2e-admin");
      await p.getByLabel("비밀번호").fill(process.env.PASSWORD ?? "e2e-admin-password-1234");
      await p.keyboard.press("Enter");
    });
    const demo = await open((p) => p.getByRole("button", { name: "체험으로 둘러보기" }).click());
    const search = async (p) => {
      await p.getByLabel("검색어").fill("화면 확인");
      await p.keyboard.press("Enter");
      await p.getByText("끊을 곳이 없는 긴 줄").first().waitFor();
      await p.getByText("스택 보기").first().click();
    };
    const pages = [
      [admin, "요약(경고)", "/admin"], [admin, "배치 현황", "/admin/batch"],
      [admin, "대사 상세", `/admin/batch/reconciliations/${run}`], [admin, "고액현금거래", "/admin/ctr-reports"],
      [admin, "서버 로그(긴 줄·스택)", "/admin/server-logs", search],
      [demo, "체험 배치 현황", "/admin/batch"], [demo, "체험 고액현금거래", "/admin/ctr-reports"], [demo, "체험 서버 로그", "/admin/server-logs"],
    ];
    for (const width of [1440, 768, 375]) {
      for (const [page, name, path, act] of pages) {
        await page.setViewportSize({ width, height: 900 });
        await page.goto(B + path);
        await page.waitForLoadState("networkidle");
        if (act) await act(page);
        await page.waitForTimeout(100);
        results.push([name, width, await page.evaluate(check)]);
        if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${name}-${width}.png` });
      }
    }
    // 키보드만으로 스택을 펼치고 접는다.
    await admin.goto(B + "/admin/server-logs");
    await admin.getByLabel("검색어").fill("예상하지 못한 오류");
    await admin.keyboard.press("Enter");
    const stack = admin.locator("details, [aria-expanded]").first();
    await stack.waitFor();
    let outline = null;
    for (let i = 0; i < 60 && outline === null; i++) {
      await admin.keyboard.press("Tab");
      outline = await admin.evaluate(() => (/스택/.test(document.activeElement?.textContent ?? "") && document.activeElement.tagName !== "BODY" ? getComputedStyle(document.activeElement).outlineStyle : null));
    }
    const shown = () => admin.getByText("com.jbank.verylongpackagename.module0").first().isVisible();
    const before = await shown();
    await admin.keyboard.press("Enter");
    const opened = await shown();
    console.log(`키보드: 초점 테두리 ${outline}, 펼치기 전 ${before}, Enter 뒤 ${opened}`);
  } finally {
    db(`delete from reconciliation_mismatches where run_id = ${run}`);
    db(`delete from reconciliation_runs where run_id = ${run}`);
    await browser.close();
  }
  console.log("| 화면 | 폭 | 가로 넘침(px) | 잘린 요소 | 가장 낮은 대비(글자 수) | 4.5 미만 | 44px 미만 |\n| --- | --- | --- | --- | --- | --- | --- |");
  for (const [name, width, r] of results) {
    console.log(`| ${name} | ${width} | ${r.overflow} | ${r.clipped.length} | ${r.min} (${r.n}) | ${r.low.length} | ${r.small.length} |`, [...r.clipped.slice(0, 3), ...r.low.slice(0, 3), ...r.small.slice(0, 3)].join("; "));
  }
  console.log("콘솔 오류", errors.length, [...new Set(errors)].slice(0, 5));
})().catch((e) => { console.error(e); process.exit(1); });
