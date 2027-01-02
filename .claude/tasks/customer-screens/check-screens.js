// 고객 화면 전부를 실제 브라우저로 열어 모양·조작 요소·가림·대비를 확인한다(FE-04·05, REQ-05~07·13·14).
//
// 실행: 백엔드(local,seed, 데모 번호 켬)와 프론트(:3000)를 띄운 뒤 저장소 루트에서
//   node .claude/tasks/customer-screens/check-screens.js [화면 이름 일부]
// 화면 사진은 SCREEN_SHOT_DIR을 주면 저장한다.
//
// 화면마다 "있어야 하는 조작 요소"를 모두 적어 실제와 비교한다. 적지 않은 버튼이 나오거나 적은 것이 없으면 실패다.
const { chromium } = require("playwright");
const fs = require("node:fs");
const path = require("node:path");

const ROOT = path.resolve(__dirname, "../../..");
const FRONT = path.join(ROOT, "apps/frontend");
const BASE = process.env.BASE_URL ?? "http://localhost:3000";
const SHOTS = process.env.SCREEN_SHOT_DIR;
const ONLY = process.argv[2];
const SIZES = [
  { width: 393, height: 852 },
  { width: 390, height: 844 },
];

const BRAND = "rgb(1, 20, 167)"; // #0114A7
const BUTTON = { height: 56, radius: "14px" };
const TITLE = { size: "24px", weight: "700" };

const DIGITS = ["0", "1", "2", "3", "4", "5", "6", "7", "8", "9"];
const AMOUNT_KEYS = [...DIGITS, "00", "지우기"];
const PIN_KEYS = [...DIGITS, "재배열", "지우기"];
const CHIPS = ["+1만", "+10만", "+100만", "전액"];
const TABS = ["홈", "상품", "내역", "전체"];
const ACCOUNT_ROW = /^입출금통장 계좌번호 .*N원$/;

// open: 화면까지 가는 방법. controls: 보여야 하는 조작 요소 전부("?"로 시작하면 있어도 되고 없어도 된다).
// bottom: 화면 아래 붙는 주요 버튼. title: 화면 제목. danger: 주요 버튼이 위험 색이다.
const SCREENS = [
  { name: "시작", path: "/welcome", controls: ["제이뱅크 시작하기", "이미 계좌가 있으신가요?"], bottom: "제이뱅크 시작하기" },
  { name: "가입 이름", path: "/signup/name", controls: ["뒤로가기", "이름", "다음"], bottom: "다음", title: "이름을 입력해주세요" },
  { name: "가입 주민등록번호", open: (p) => signupTo(p, "ssn"), controls: ["뒤로가기", "앞 6자리", "뒤 7자리", "다음"], bottom: "다음", title: "주민등록번호를 입력해주세요" },
  { name: "가입 휴대폰번호", open: (p) => signupTo(p, "phone"), controls: ["뒤로가기", "휴대폰번호", "인증번호 받기"], bottom: "인증번호 받기", title: "휴대폰번호를 입력해주세요" },
  { name: "가입 인증번호", open: (p) => signupTo(p, "otp"), controls: ["뒤로가기", "인증번호", /^인증번호 다시 받기/, "확인"], bottom: "확인", title: "인증번호를 입력해주세요" },
  { name: "가입 간편비밀번호", open: (p) => signupTo(p, "pin"), controls: ["뒤로가기", ...PIN_KEYS], title: "간편비밀번호" },
  { name: "로그인 아이디", path: "/login/id", controls: ["뒤로가기", "로그인ID", "비밀번호", "로그인", "회원가입"], bottom: "로그인", title: "로그인" },
  { name: "로그인 간편비밀번호", open: openPinLogin, controls: ["뒤로가기", "다른 방법으로 로그인", ...PIN_KEYS], title: "간편비밀번호" },
  { name: "로그인 잠김", open: openLocked, controls: ["로그인 화면으로"], bottom: "로그인 화면으로", title: "계정이 잠겼습니다" },
  { name: "홈", auth: true, path: "/", controls: [/^입출금통장 계좌번호/, "?계좌번호 N원", "계좌번호 복사", "가져오기", "이체하기", "?이체", "예약·자동이체", "내 가입상품", ...TABS] },
  { name: "계좌개설", auth: true, path: "/accounts/open", controls: ["뒤로가기", "계좌 개설하기"], bottom: "계좌 개설하기", title: "계좌개설" },
  { name: "EDD", auth: true, path: "/signup/edd", controls: ["뒤로가기", "거래목적", "자금원천", "증빙자료 참조번호", "제출"], bottom: "제출", title: "추가 확인이 필요해요" },
  { name: "계좌상세", auth: true, path: (f) => `/accounts/${f.id}`, controls: ["뒤로가기", "거래내역", "입금", "출금", "이체", "계좌해지"] },
  { name: "입금 금액", auth: true, path: (f) => `/accounts/${f.id}/deposit`, controls: ["뒤로가기", "취소", ...AMOUNT_KEYS, "다음"], bottom: "다음", title: "얼마를 입금할까요?" },
  { name: "입금 확인", auth: true, open: (p, f) => amountThen(p, `/accounts/${f.id}/deposit`), controls: ["뒤로가기", "취소", "입금하기"], bottom: "입금하기", title: "N원을 입금할까요?" },
  { name: "출금 금액", auth: true, path: (f) => `/accounts/${f.id}/withdraw`, controls: ["뒤로가기", "취소", ...AMOUNT_KEYS, "다음"], bottom: "다음", title: "얼마를 출금할까요?" },
  { name: "출금 확인", auth: true, open: (p, f) => amountThen(p, `/accounts/${f.id}/withdraw`), controls: ["뒤로가기", "취소", "출금하기"], bottom: "출금하기", title: "N원을 출금할까요?" },
  { name: "가져오기", auth: true, path: (f) => `/accounts/${f.id}/pull`, controls: ["뒤로가기", /^가져올 통장/, /^가져올 금액/, "가져오기"], bottom: "가져오기", title: "얼마를 가져올까요?" },
  { name: "계좌해지", auth: true, path: (f) => `/accounts/${f.id}/close`, controls: ["뒤로가기", "계좌해지"], bottom: "계좌해지", title: "계좌해지", danger: true },
  { name: "송금 받는 계좌", auth: true, path: (f) => `/accounts/${f.id}/transfer`, controls: ["뒤로가기", "취소", "받는 계좌번호", /^최근 /, ACCOUNT_ROW, "다음"], bottom: "다음", title: "어디로 보낼까요?" },
  { name: "송금 금액", auth: true, open: (p, f) => transferTo(p, f, "amount"), controls: ["뒤로가기", "취소", ...CHIPS, ...AMOUNT_KEYS, "다음"], bottom: "다음", title: "얼마를 보낼까요?" },
  { name: "송금 확인", auth: true, open: (p, f) => transferTo(p, f, "confirm"), controls: ["뒤로가기", "취소", "받는 사람에게 보일 메모", "보내기"], bottom: "보내기", title: "이서연님에게 N원을 보낼까요?" },
  { name: "송금 인증번호", auth: true, open: (p, f) => transferTo(p, f, "otp"), controls: ["뒤로가기", "취소", "인증번호", "확인"], bottom: "확인", title: "인증번호를 입력해주세요" },
  { name: "송금 완료", auth: true, open: (p, f) => transferTo(p, f, "done"), controls: ["추가이체", "확인"], bottom: "확인", title: "이서연님에게 N원을 보냈어요" },
  { name: "내역 탭", auth: true, path: "/history", controls: ["계좌", "거래 종류", "시작일", "종료일", "?더 보기", ...TABS], title: "내역" },
  { name: "계좌별 내역", auth: true, path: (f) => `/accounts/${f.id}/transactions`, controls: ["뒤로가기", "거래 종류", "시작일", "종료일", "?더 보기"], title: "거래내역" },
  { name: "예약 목록", auth: true, path: "/scheduled-transfers", controls: ["뒤로가기", /^이서연님에게 /, "예약·자동이체 등록하기", "?더 보기"], bottom: "예약·자동이체 등록하기", title: "예약·자동이체" },
  { name: "예약 상세", auth: true, path: (f) => `/scheduled-transfers/${f.scheduledId}`, controls: ["뒤로가기", "예약 취소하기"], bottom: "예약 취소하기", title: "이서연님에게 N원", danger: true },
  { name: "예약 등록 출금계좌", auth: true, path: "/scheduled-transfers/new", controls: ["뒤로가기", "취소", ACCOUNT_ROW], title: "어느 계좌에서 보낼까요?" },
  { name: "예약 등록 받는 계좌", auth: true, open: (p, f) => scheduleTo(p, f, "recipient"), controls: ["뒤로가기", "취소", "받는 계좌번호", /^최근 /, ACCOUNT_ROW, "다음"], bottom: "다음", title: "어디로 보낼까요?" },
  { name: "예약 등록 금액", auth: true, open: (p, f) => scheduleTo(p, f, "amount"), controls: ["뒤로가기", "취소", ...CHIPS.slice(0, 3), ...AMOUNT_KEYS, "다음"], bottom: "다음", title: "얼마를 보낼까요?" },
  { name: "예약 등록 날짜", auth: true, open: (p, f) => scheduleTo(p, f, "schedule"), controls: ["뒤로가기", "취소", "한 번만", "매달", "시작일", "매달 보낼 날", "종료일(선택)", "다음"], bottom: "다음", title: "언제 보낼까요?" },
  { name: "예약 등록 확인", auth: true, open: (p, f) => scheduleTo(p, f, "confirm"), controls: ["뒤로가기", "취소", "받는 사람에게 보일 메모", "등록하기"], bottom: "등록하기", title: "이서연님에게 매달 N원을 보낼까요?" },
  { name: "전체", auth: true, path: "/menu", controls: ["이체하기", "가져오기", "예약·자동이체", "거래내역", "계좌 개설", "예적금 상품", "내 가입상품", "로그아웃", ...TABS], title: "전체" },
  { name: "상품 목록", auth: true, path: "/products", controls: [/^J키즈 적금/, /^J팜 농장/, "내 가입상품", ...TABS], title: "상품" },
  { name: "상품 상세", auth: true, path: "/products/j-farm", controls: ["뒤로가기", "가입하기"], bottom: "가입하기", title: "J팜 농장" },
  { name: "상품 가입 계좌", auth: true, path: "/products/j-farm/subscribe", controls: ["뒤로가기", "취소", ACCOUNT_ROW], title: "어느 계좌에서 가입할까요?" },
  { name: "상품 가입 금액", auth: true, open: openSubscribeAmount, controls: ["뒤로가기", "취소", ...AMOUNT_KEYS, "가입하기"], bottom: "가입하기", title: "얼마를 가입할까요?" },
  { name: "가입상품", auth: true, path: "/contracts", controls: ["뒤로가기", "?더 보기"], title: "내 가입상품" },
];

// 없앤 주소는 정해 둔 곳으로 가야 한다(REQ-13·14, REQ-05의 새로고침).
const REDIRECTS = [
  ["/benefits", "/"],
  ["/services", "/"],
  ["/menu/settings", "/menu"],
  ["/products/credit-loan", "/products"],
  ["/products/one-checkcard", "/products"],
  ["/products/j-kids-account", "/products"],
  ["/products/credit-loan/subscribe", "/products"],
  ["/signup/pin", "/signup/name"],
  ["/signup/otp", "/signup/name"],
];

let phoneSeq = 0;
function newPhone() {
  phoneSeq += 1;
  return `010${String(Date.now() + phoneSeq).slice(-8)}`;
}

async function typeInto(page, label, value) {
  await page.getByLabel(label, { exact: true }).pressSequentially(value);
}
async function press(page, name) {
  await page.getByRole("button", { name, exact: true }).click();
}
async function pressDigits(page, digits) {
  for (const d of digits) await press(page, d);
}
async function shownCode(page) {
  return (await page.getByText(/데모용 인증번호 \d{6}/).textContent()).match(/\d{6}/)[0];
}

/** 가입 단계를 실제 API로 밟아 간다. 가입(고객 생성)은 하지 않는다. */
async function signupTo(page, step) {
  await page.goto("/signup/name");
  await typeInto(page, "이름", "화면검사");
  await press(page, "다음");
  await page.waitForURL("**/signup/ssn");
  if (step === "ssn") return;
  await typeInto(page, "앞 6자리", "990101");
  await typeInto(page, "뒤 7자리", "1234567");
  await press(page, "다음");
  await page.waitForURL("**/signup/phone");
  if (step === "phone") return;
  await typeInto(page, "휴대폰번호", newPhone());
  await press(page, "인증번호 받기");
  await page.waitForURL("**/signup/otp");
  if (step === "otp") return;
  await typeInto(page, "인증번호", await shownCode(page));
  await press(page, "확인");
  await page.waitForURL("**/signup/pin");
}

async function openPinLogin(page) {
  await page.goto("/welcome");
  await page.evaluate(() => localStorage.setItem("jbank_last_login_id", "kim01"));
  await page.goto("/login");
  await page.getByText("간편비밀번호").first().waitFor();
}

async function openLocked(page) {
  await page.route("**/auth/login", (route) =>
    route.fulfill({
      status: 423,
      json: { success: false, error: { code: "AUTH_002_ACCOUNT_LOCKED", message: "잠김" } },
    }),
  );
  await page.goto("/login/id");
  await page.getByLabel("로그인ID").fill("kim01");
  await page.getByLabel("비밀번호").fill("x");
  await press(page, "로그인");
  await page.getByText("계정이 잠겼습니다").first().waitFor();
}

async function amountThen(page, url) {
  await page.goto(url);
  await page.getByRole("button", { name: "1", exact: true }).waitFor();
  await page.waitForLoadState("networkidle");
  await press(page, "1");
  await press(page, "다음");
}

/** 돈이 움직이지 않게 이체 요청만 가짜로 답한다. 예금주 조회는 실제 서버로 간다. */
async function transferTo(page, f, step) {
  await page.route("**/api/v1/transfers", (route) =>
    route.fulfill({
      status: step === "otp" ? 202 : 200,
      json: {
        success: true,
        data:
          step === "otp"
            ? { transactionId: "1", status: "PENDING_OTP", demoOtpCode: "482910" }
            : { transactionId: "1", status: "COMPLETED" },
      },
    }),
  );
  await page.goto(`/accounts/${f.id}/transfer`);
  await typeInto(page, "받는 계좌번호", f.toAccountNumber.replace(/\D/g, ""));
  await page.getByText("이서연").first().waitFor();
  await press(page, "다음");
  await page.getByText("얼마를 보낼까요?").waitFor();
  await page.waitForLoadState("networkidle");
  if (step === "amount") return;
  await press(page, "1");
  await press(page, "다음");
  await page.waitForURL("**/transfer/confirm");
  if (step === "confirm") return;
  await press(page, "보내기");
  if (step === "otp") await page.waitForURL("**/transfer/otp");
  else await page.getByText("보냈어요").waitFor();
}

async function scheduleTo(page, f, step) {
  await page.goto("/scheduled-transfers/new");
  await page.getByRole("button", { name: new RegExp(f.accountNumber) }).click();
  await page.getByText("어디로 보낼까요?").waitFor();
  await page.waitForLoadState("networkidle");
  if (step === "recipient") return;
  await typeInto(page, "받는 계좌번호", f.toAccountNumber.replace(/\D/g, ""));
  await page.getByText("이서연").first().waitFor();
  await press(page, "다음");
  if (step === "amount") return;
  await press(page, "1");
  await press(page, "다음");
  await page.getByRole("radio", { name: "매달" }).click();
  if (step === "schedule") return;
  await press(page, "다음");
}

async function openSubscribeAmount(page, f) {
  await page.goto("/products/j-farm/subscribe");
  await page.getByRole("button", { name: new RegExp(f.accountNumber) }).click();
}

/** 브라우저 안에서 실행한다. 보이는 요소만 센다. */
function inspect() {
  const visible = (el) => {
    const r = el.getBoundingClientRect();
    const s = getComputedStyle(el);
    return r.width > 0 && r.height > 0 && s.visibility !== "hidden" && s.opacity !== "0";
  };
  const squash = (t) =>
    (t ?? "")
      .replace(/\s+/g, " ")
      .trim()
      .replace(/\d{3}-\d{6}-\d/g, "계좌번호")
      .replace(/[\d,]+원/g, "N원");
  const nameOf = (el) =>
    squash(
      el.getAttribute("aria-label") ||
        el.labels?.[0]?.innerText ||
        (["INPUT", "SELECT"].includes(el.tagName) ? el.placeholder : el.innerText),
    );
  const isControl = "a[href], button, input, select, textarea, summary, [role=button], [role=switch], [role=radio], [role=tab]";
  const app = (el) => !el.closest("footer") && !el.closest('[data-demo-project="true"]');
  const controls = [...document.querySelectorAll(isControl)].filter((el) => visible(el) && app(el));

  const box = (el) => {
    const s = getComputedStyle(el);
    const r = el.getBoundingClientRect();
    return { bg: s.backgroundColor, radius: s.borderTopLeftRadius, height: Math.round(r.height), top: r.top, bottom: r.bottom };
  };

  // 링크·버튼이 아닌데 누를 수 있을 것처럼 보이는 요소: 화살표·메뉴 모양 아이콘, 손가락 커서, 밑줄 글자.
  const menuIcon = /lucide-(chevron|arrow|ellipsis|more|pencil|settings|search|star|bell|plus|circle-plus|copy|zap|message)/;
  const inControl = (el) => el.closest(isControl + ", label");
  const fake = [
    ...[...document.querySelectorAll("svg")].filter((el) => menuIcon.test(el.getAttribute("class") ?? "")),
    ...[...document.querySelectorAll("img")].filter((el) => /chevron|back|icon-/.test(el.getAttribute("src") ?? "")),
    ...[...document.querySelectorAll("p, span, div, li")].filter((el) => {
      const s = getComputedStyle(el);
      return s.cursor === "pointer" || s.textDecorationLine.includes("underline");
    }),
  ]
    .filter((el) => visible(el) && app(el) && !inControl(el))
    .map((el) => `${el.tagName.toLowerCase()}(${(el.getAttribute("class") ?? el.getAttribute("src") ?? "").slice(0, 40)})`);

  // 글자 대비. 캔버스로 색을 읽어 oklch 같은 표기도 같은 방법으로 계산한다.
  const ctx = Object.assign(document.createElement("canvas"), { width: 1, height: 1 }).getContext("2d", { willReadFrequently: true });
  const rgba = (color) => {
    ctx.clearRect(0, 0, 1, 1);
    ctx.fillStyle = color;
    ctx.fillRect(0, 0, 1, 1);
    return [...ctx.getImageData(0, 0, 1, 1).data];
  };
  const lum = ([r, g, b]) => {
    const f = (v) => ((v /= 255) <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4);
    return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
  };
  const backOf = (el) => {
    for (let e = el; e; e = e.parentElement) {
      const c = rgba(getComputedStyle(e).backgroundColor);
      if (c[3] > 250) return c;
    }
    return [255, 255, 255, 255];
  };
  const low = new Set();
  const check = (el, color, text) => {
    const s = getComputedStyle(el);
    const size = parseFloat(s.fontSize);
    const large = size >= 24 || (size >= 18.66 && Number(s.fontWeight) >= 700);
    const a = lum(rgba(color));
    const b = lum(backOf(el));
    const ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    if (ratio < (large ? 3 : 4.5)) low.add(`"${squash(text).slice(0, 20)}" ${ratio.toFixed(2)}`);
  };
  const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  while (walker.nextNode()) {
    const el = walker.currentNode.parentElement;
    if (!walker.currentNode.textContent.trim() || !visible(el) || !app(el) || el.closest(":disabled, option, script, style")) continue;
    check(el, getComputedStyle(el).color, walker.currentNode.textContent);
  }
  for (const input of document.querySelectorAll("input[placeholder]")) {
    if (visible(input) && !input.disabled && !input.value) check(input, getComputedStyle(input, "::placeholder").color, input.placeholder);
  }

  return {
    names: controls.map(nameOf),
    boxes: controls.map((el) => ({ name: nameOf(el), ...box(el), disabled: !!el.disabled })),
    inputs: controls.filter((el) => /^(INPUT|SELECT)$/.test(el.tagName) && el.type !== "radio").map((el) => ({ name: nameOf(el), ...box(el) })),
    headings: [...document.querySelectorAll("h1")].filter(visible).map((el) => {
      const s = getComputedStyle(el);
      return { text: squash(el.innerText), size: s.fontSize, weight: s.fontWeight };
    }),
    unnamed: controls.filter((el) => !nameOf(el)).length,
    fake,
    low: [...low],
    overflow: document.scrollingElement.scrollWidth - window.innerWidth,
  };
}

/** 아래 붙는 버튼이 화면 안에 다 보이고 다른 것에 덮이지 않았는지. */
function bottomState(name) {
  const el = [...document.querySelectorAll("a[href], button")].filter((b) => (b.innerText ?? "").trim() === name && b.getBoundingClientRect().height > 0).pop();
  if (!el) return "없음";
  const r = el.getBoundingClientRect();
  if (r.bottom > window.innerHeight || r.top < 0) return `화면 밖(아래 ${Math.round(r.bottom - window.innerHeight)}px)`;
  const hit = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
  return hit && (el.contains(hit) || hit.contains(el)) ? "" : "다른 요소에 가림";
}

const matches = (want, name) => (want instanceof RegExp ? want.test(name) : name === want.replace(/^\?/, ""));

async function checkScreen(page, screen) {
  const bad = [];
  for (const [i, size] of SIZES.entries()) {
    await page.setViewportSize(size);
    await page.waitForTimeout(100);
    const r = await page.evaluate(inspect);
    const at = `${size.width}px`;
    if (r.overflow > 0) bad.push(`${at} 가로로 ${r.overflow}px 넘침`);
    if (screen.bottom) {
      const state = await page.evaluate(bottomState, screen.bottom);
      if (state) bad.push(`${at} 하단 버튼 "${screen.bottom}" ${state}`);
    }
    if (i > 0) continue; // 나머지는 폭과 상관없다.

    const extra = r.names.filter((n) => !screen.controls.some((c) => matches(c, n)));
    const missing = screen.controls.filter((c) => !(typeof c === "string" && c.startsWith("?")) && !r.names.some((n) => matches(c, n)));
    if (extra.length) bad.push(`목록에 없는 조작 요소: ${[...new Set(extra)].map((n) => n || "(이름 없음)").join(", ")}`);
    if (missing.length) bad.push(`있어야 할 조작 요소 없음: ${missing.join(", ")}`);
    if (r.unnamed) bad.push(`이름을 읽을 수 없는 버튼 ${r.unnamed}개`);
    if (r.fake.length) bad.push(`버튼이 아닌데 누를 수 있어 보임: ${[...new Set(r.fake)].join(", ")}`);
    if (r.low.length) bad.push(`대비 부족: ${r.low.slice(0, 5).join(", ")}${r.low.length > 5 ? ` 외 ${r.low.length - 5}개` : ""}`);

    if (screen.bottom) {
      const b = r.boxes.filter((x) => x.name === screen.bottom).pop();
      if (b && (b.height !== BUTTON.height || b.radius !== BUTTON.radius)) bad.push(`주요 버튼 모양 다름: 높이 ${b.height}, 모서리 ${b.radius}`);
      if (b && !b.disabled && !screen.danger && b.bg !== BRAND) bad.push(`주요 버튼 색 다름: ${b.bg}`);
    }
    for (const input of r.inputs) {
      if (input.height !== BUTTON.height || input.radius !== BUTTON.radius) bad.push(`입력칸 "${input.name}" 모양 다름: 높이 ${input.height}, 모서리 ${input.radius}`);
    }
    const back = r.boxes.find((b) => b.name === "뒤로가기");
    if (back && back.height !== 44) bad.push(`뒤로가기 버튼 높이 ${back.height}`);
    if (screen.title) {
      const h = r.headings.find((x) => x.text === screen.title);
      if (!h) bad.push(`제목(h1) "${screen.title}" 없음: ${r.headings.map((x) => x.text).join(" / ") || "h1 없음"}`);
      else if (h.size !== TITLE.size || h.weight !== TITLE.weight) bad.push(`제목 글자 다름: ${h.size}/${h.weight}`);
    }
    if (SHOTS) await page.screenshot({ path: path.join(SHOTS, `${screen.name}.png`) });

    // 브라우저 글자 크기 200%. 글자가 실제로 커지고, 커진 뒤에도 옆으로 넘치거나 버튼이 사라지지 않아야 한다.
    const grown = await page.evaluate(async () => {
      const el = [...document.querySelectorAll("h1, button, a, p")].find((e) => e.innerText?.trim() && !e.closest("footer") && !e.closest("[data-demo-project]"));
      const before = el ? parseFloat(getComputedStyle(el).fontSize) : 0;
      document.documentElement.style.fontSize = "200%";
      await new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r)));
      return {
        grew: el ? parseFloat(getComputedStyle(el).fontSize) >= before * 1.9 : true,
        overflow: document.scrollingElement.scrollWidth - window.innerWidth,
      };
    });
    if (!grown.grew) bad.push("브라우저 글자 크기를 200%로 해도 글자가 커지지 않음");
    if (grown.overflow > 0) bad.push(`글자 200%에서 가로로 ${grown.overflow}px 넘침`);
    if (screen.bottom) {
      const state = await page.evaluate((name) => {
        const el = [...document.querySelectorAll("a[href], button")].filter((b) => b.innerText?.trim() === name).pop();
        el?.scrollIntoView({ block: "center" });
        return !el;
      }, screen.bottom);
      const covered = state ? "없음" : await page.evaluate(bottomState, screen.bottom);
      if (covered) bad.push(`글자 200%에서 하단 버튼 "${screen.bottom}" ${covered}`);
    }
    if (SHOTS) await page.screenshot({ path: path.join(SHOTS, `${screen.name}-200.png`) });
    await page.evaluate(() => (document.documentElement.style.fontSize = ""));
  }
  return bad;
}

/** Tab·글자·Enter만으로 name을 가진 요소까지 옮겨 간다. */
async function tabTo(page, name) {
  for (let i = 0; i < 60; i += 1) {
    const now = await page.evaluate(() => {
      const el = document.activeElement;
      return (el?.getAttribute("aria-label") || el?.labels?.[0]?.innerText || el?.innerText || "").trim();
    });
    if (now === name) {
      const ring = await page.evaluate(() => {
        const s = getComputedStyle(document.activeElement);
        return s.outlineStyle !== "none" || s.boxShadow !== "none";
      });
      if (!ring) throw new Error(`"${name}"에 초점 표시가 보이지 않음`);
      return;
    }
    await page.keyboard.press("Tab");
  }
  throw new Error(`Tab으로 "${name}"에 갈 수 없음`);
}
async function keyPress(page, name) {
  await tabTo(page, name);
  await page.keyboard.press("Enter");
}

/** 키보드만으로 가입을 끝낸다. 실제 고객이 하나 생긴다. */
async function keyboardSignup(page) {
  await page.goto("/signup/name");
  await tabTo(page, "이름");
  await page.keyboard.type("키보드");
  await page.keyboard.press("Enter");
  await page.waitForURL("**/signup/ssn");
  await tabTo(page, "앞 6자리");
  await page.keyboard.type("990101");
  await tabTo(page, "뒤 7자리");
  await page.keyboard.type(`1${String(Date.now()).slice(-6)}`);
  await page.keyboard.press("Enter");
  await page.waitForURL("**/signup/phone");
  await tabTo(page, "휴대폰번호");
  await page.keyboard.type(newPhone());
  await page.keyboard.press("Enter");
  await page.waitForURL("**/signup/otp");
  const code = await shownCode(page);
  await tabTo(page, "인증번호");
  await page.keyboard.type(code);
  await page.keyboard.press("Enter");
  await page.waitForURL("**/signup/pin");
  for (let round = 0; round < 2; round += 1) {
    for (const d of "135790") await keyPress(page, d);
    if (round === 0) await page.getByText("다시 한 번 입력해주세요").waitFor();
  }
  await page.waitForURL("**/accounts/open");
  // 가입에 쓴 값이 브라우저 저장소에 남지 않는다(REQ-05).
  const stored = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }));
  for (const secret of ["135790", "990101", code]) {
    if (stored.includes(secret)) throw new Error("브라우저 저장소에 가입 입력값이 남음");
  }
}

/** 키보드만으로 송금을 끝낸다. 이체 요청은 가짜로 답한다. */
async function keyboardTransfer(page, f) {
  await page.route("**/api/v1/transfers", (route) =>
    route.fulfill({ status: 200, json: { success: true, data: { transactionId: "1", status: "COMPLETED" } } }),
  );
  await page.goto(`/accounts/${f.id}/transfer`);
  await tabTo(page, "받는 계좌번호");
  await page.keyboard.type(f.toAccountNumber.replace(/\D/g, ""));
  await page.getByText("이서연").first().waitFor();
  await keyPress(page, "다음");
  await page.getByText("얼마를 보낼까요?").waitFor();
  await page.waitForLoadState("networkidle");
  await keyPress(page, "1");
  await keyPress(page, "다음");
  await page.waitForURL("**/transfer/confirm");
  await keyPress(page, "보내기");
  await page.getByText("보냈어요").waitFor();
}

/** 화면 코드에 색 16진수를 직접 적은 곳. 색은 globals.css의 토큰으로만 쓴다. */
function hexInCode() {
  const found = [];
  const walk = (dir) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      const p = path.join(dir, e.name);
      if (e.isDirectory()) walk(p);
      else if (/\.tsx?$/.test(e.name) && !/\.test\./.test(e.name)) {
        const n = (fs.readFileSync(p, "utf8").match(/#[0-9a-fA-F]{6}\b/g) ?? []).length;
        if (n) found.push(`${path.relative(FRONT, p)} ${n}개`);
      }
    }
  };
  ["app", "components", "lib"].forEach((d) => walk(path.join(FRONT, d)));
  return found;
}

/** 로그인한 상태와, 검사에 쓸 계좌·예약을 준비한다. */
async function prepare(browser) {
  const context = await browser.newContext({ baseURL: BASE });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);
  await page.goto("/login/id");
  await page.getByLabel("로그인ID").fill("kim01");
  await page.getByLabel("비밀번호").fill("seed-password-1234");
  await page.getByRole("button", { name: "로그인" }).click();
  await page.waitForURL(`${BASE}/`);
  const customerId = await page.evaluate(() => JSON.parse(localStorage.getItem("jbank-auth")).state.customerId);

  const api = async (method, url, data) => {
    const csrf = (await context.cookies()).find((c) => c.name === "XSRF-TOKEN")?.value ?? "";
    const res = await context.request.fetch(`/api/proxy/api/v1${url}`, {
      method,
      data,
      headers: { "X-CSRF-TOKEN": csrf, "Idempotency-Key": crypto.randomUUID() },
    });
    const body = await res.json().catch(() => ({}));
    if (!res.ok()) throw new Error(`${method} ${url} ${res.status()} ${JSON.stringify(body)}`);
    return body.data;
  };
  const list = async () => (await api("GET", `/customers/${customerId}/accounts?status=ACTIVE&size=20`)).content;
  let accounts = await list();
  while (accounts.length < 2) {
    await api("POST", "/accounts", { productType: "CHECKING", initialDeposit: 0 });
    accounts = await list();
  }
  const [from] = accounts;
  await api("POST", `/accounts/${from.accountId}/deposit`, { amount: 1000, channel: "INTERNET_BANKING" });

  // 받는 사람은 seed 고객 lee01. 최근 받는 계좌에 나오도록 1원을 실제로 보낸다.
  const other = await browser.newContext({ baseURL: BASE });
  const login = await other.request.post("/api/proxy/api/v1/auth/login", { data: { loginId: "lee01", password: "seed-password-1234" } });
  const leeId = (await login.json()).data.customerId;
  const lee = (await (await other.request.get(`/api/proxy/api/v1/customers/${leeId}/accounts?status=ACTIVE&size=20`)).json()).data.content[0];
  await other.close();
  await api("POST", "/transfers", { fromAccountNumber: from.accountNumber, toAccountNumber: lee.accountNumber, amount: 1 });

  const day = new Date(Date.now() + 9 * 3600_000 + 20 * 86400_000).toISOString().slice(0, 10);
  const scheduled = await api("POST", "/scheduled-transfers", {
    fromAccountNumber: from.accountNumber,
    toAccountNumber: lee.accountNumber,
    amount: 1,
    repeatType: "ONCE",
    startDate: day,
  });
  const state = await context.storageState();
  return {
    fixture: { id: from.accountId, accountNumber: from.accountNumber, toAccountNumber: lee.accountNumber, scheduledId: scheduled.scheduledTransferId },
    state,
    cleanup: async () => {
      await api("POST", `/scheduled-transfers/${scheduled.scheduledTransferId}/cancel`);
      await context.close();
    },
  };
}

(async () => {
  const started = Date.now();
  const browser = await chromium.launch();
  const { fixture, state, cleanup } = await prepare(browser);
  let failed = 0;
  let passed = 0;
  const report = (name, bad) => {
    if (bad.length) failed += 1;
    else passed += 1;
    console.log(`${bad.length ? "FAIL" : "ok  "} ${name}`);
    for (const b of bad) console.log(`       - ${b}`);
  };
  const run = async (name, auth, work) => {
    if (ONLY && !name.includes(ONLY)) return;
    // 화면마다 새 창을 써서 앞 화면의 입력이 섞이지 않게 한다.
    const context = await browser.newContext({ baseURL: BASE, viewport: SIZES[0], storageState: auth ? state : undefined });
    const page = await context.newPage();
    page.setDefaultTimeout(8000);
    try {
      report(name, (await work(page)) ?? []);
    } catch (error) {
      report(name, [`열 수 없음: ${String(error.message).split("\n")[0]}`]);
    }
    await context.close();
  };

  try {
    const jobs = [
      ...SCREENS.map((s) => () =>
        run(s.name, s.auth, async (page) => {
          if (s.open) await s.open(page, fixture);
          else await page.goto(typeof s.path === "function" ? s.path(fixture) : s.path);
          await page.waitForLoadState("networkidle");
          return checkScreen(page, s);
        }),
      ),
      ...REDIRECTS.map(([from, to]) => () =>
        run(`주소 ${from}`, true, async (page) => {
          await page.goto(from);
          await page.waitForLoadState("networkidle");
          const now = new URL(page.url()).pathname;
          return now === to ? [] : [`${to}(으)로 가야 하는데 ${now}`];
        }),
      ),
      () => run("키보드 가입", false, keyboardSignup),
      () => run("키보드 송금", true, (page) => keyboardTransfer(page, fixture)),
    ];
    // 네 개씩 함께 돌려 1분 안에 끝낸다.
    await Promise.all(
      Array.from({ length: 4 }, async () => {
        while (jobs.length) await jobs.shift()();
      }),
    );
    if (!ONLY) report("화면 코드에 색 16진수 없음", hexInCode());
  } finally {
    await cleanup();
    await browser.close();
  }
  console.log(`\n통과 ${passed}, 실패 ${failed} (${Math.round((Date.now() - started) / 1000)}초)`);
  process.exitCode = failed ? 1 : 0;
})();
