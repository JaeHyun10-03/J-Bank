import { execFileSync, execSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { Page, expect } from "@playwright/test";
import Redis from "ioredis";

/** SeedDataRunner가 만드는 고정 계정. */
export const SEED_CUSTOMERS = {
  kim: { loginId: "kim01", password: "seed-password-1234" },
  lee: { loginId: "lee01", password: "seed-password-1234", name: "이서연" },
};

export async function login(page: Page, loginId: string, password: string) {
  await page.goto("/login");
  await page.waitForURL("**/login/id");
  await page.getByLabel("로그인ID").fill(loginId);
  await page.getByLabel("비밀번호").fill(password);
  await page.getByRole("button", { name: "로그인" }).click();
  await page.waitForURL("/");
  await expect(page.getByText("입출금통장").first()).toBeVisible();
}

/** 홈 화면의 primary 계좌 상세로 이동해 계좌번호를 얻는다. */
export async function primaryAccountNumber(page: Page): Promise<string> {
  const text = await page.getByText(/입출금통장 \d{3}-\d{6}-\d/).first().textContent();
  const match = text?.match(/\d{3}-\d{6}-\d/);
  if (!match) throw new Error("primary account number not found on home");
  return match[0];
}

export async function goToPrimaryAccount(page: Page) {
  await page.getByText(/입출금통장 \d{3}-\d{6}-\d/).first().click();
  await page.waitForURL(/\/accounts\/.+/);
}

/** OTP 키 삭제(만료 시뮬레이션)만 필요하므로 값 직렬화 포맷은 신경 쓰지 않는다. */
export function otpRedisClient(): Redis {
  return new Redis({ host: "localhost", port: 6379, lazyConnect: false });
}

/**
 * 이체·가입·예약 화면에 보이는 데모용 인증번호를 읽는다. 서버는 번호를 로그에 남기지 않으므로 백엔드를
 * JBANK_TRANSFER_OTP_DEMO_EXPOSE=true로 띄워야 한다.
 */
export async function shownOtpCode(page: Page): Promise<string> {
  const text = await page.getByText(/데모용 인증번호 \d{6}/).textContent();
  const match = text?.match(/\d{6}/);
  if (!match) throw new Error("demo OTP code not shown");
  return match[0];
}

/** 화면에 보이는 번호와 반드시 다른 번호. 고정값은 우연히 맞을 수 있다. */
export async function wrongOtpCode(page: Page): Promise<string> {
  return (await shownOtpCode(page)) === "000000" ? "111111" : "000000";
}

/** Redis에서 OTP 키를 강제로 지워 "만료" 상태를 그대로 재현한다(OtpService.verify: stored===null → EXPIRED). */
export async function expireOtp(redis: Redis, transactionId: string): Promise<void> {
  await redis.del(`transfer:otp:${transactionId}`);
}

/**
 * 예금주 조회 횟수(고객당 10분 30회)를 비운다. 시험들이 seed 고객 하나를 함께 써서, 잇달아 실행하면 앞선 실행의
 * 횟수 때문에 429가 난다. 제한 자체는 백엔드 RecipientLookupIntegrationTest가 확인한다.
 */
export async function resetRecipientLookups(loginId: string): Promise<void> {
  const customerId = queryLocalDb(`SELECT customer_id FROM customers WHERE login_id = '${loginId}'`);
  const redis = otpRedisClient();
  try {
    await redis.del(`rate:recipient-lookup:${customerId}`);
  } finally {
    redis.disconnect();
  }
}

export function randomPhone(): string {
  const suffix = Date.now().toString().slice(-8);
  return `010${suffix}`;
}

export function randomSsn(): { front: string; back: string } {
  const front = "990101";
  const back = `1${Date.now().toString().slice(-6)}`;
  return { front, back };
}

/** PinKeypad는 매 렌더마다 숫자 배치가 섞일 수 있어 위치가 아니라 버튼 텍스트로 누른다. */
export async function enterPin(page: Page, pin: string) {
  for (const digit of pin) {
    await page.getByRole("button", { name: digit, exact: true }).click();
  }
}

/** 홈의 대표 계좌에 입금하고 계좌 상세로 돌아온다. seed 계좌는 잔액 0원으로 시작한다. */
export async function depositToPrimary(page: Page, amountDigits: string) {
  await goToPrimaryAccount(page);
  await page.getByRole("link", { name: "입금", exact: true }).click();
  await page.waitForURL(/\/deposit/);
  await enterAmount(page, amountDigits);
  await page.getByRole("button", { name: "다음" }).click();
  await page.getByRole("button", { name: "입금하기" }).click();
  await expect(page.getByText("입금됐어요")).toBeVisible();
  await page.getByRole("button", { name: "확인" }).click();
}

/** 이름부터 휴대폰번호까지 넣고 인증번호 화면으로 간다. */
export async function signUpToOtp(page: Page): Promise<{ name: string; phone: string }> {
  const { front, back } = randomSsn();
  const phone = randomPhone();
  const name = `테스트${Date.now().toString().slice(-6)}`;

  await page.goto("/welcome");
  await page.getByRole("link", { name: "제이뱅크 시작하기" }).click();
  await page.waitForURL("**/signup/name");
  await page.getByLabel("이름").fill(name);
  await page.getByRole("button", { name: "다음" }).click();
  await page.waitForURL("**/signup/ssn");
  await page.getByLabel("앞 6자리").fill(front);
  await page.getByLabel("뒤 7자리").fill(back);
  await page.getByRole("button", { name: "다음" }).click();
  await page.waitForURL("**/signup/phone");
  await page.getByLabel("휴대폰번호").fill(phone);
  await page.getByRole("button", { name: "인증번호 받기" }).click();
  await page.waitForURL("**/signup/otp");
  return { name, phone };
}

/**
 * 새 고객으로 가입해 계좌개설 화면까지 간다. 공유 seed 고객의 계좌를 건드리면 안 되는 테스트에 쓴다.
 * 백엔드를 JBANK_SIGNUP_PHONE_DEMO_EXPOSE=true로 띄워야 인증번호가 화면에 보인다.
 */
export async function signUp(page: Page): Promise<{ name: string; phone: string }> {
  const customer = await signUpToOtp(page);
  await page.getByLabel("인증번호").fill(await shownOtpCode(page));
  await page.getByRole("button", { name: "확인" }).click();
  await page.waitForURL("**/signup/pin");
  await enterPin(page, "135790");
  await expect(page.getByText("다시 한 번 입력해주세요")).toBeVisible();
  await enterPin(page, "135790");
  await page.waitForURL("**/accounts/open");
  return customer;
}

/** AmountKeypad(입금/출금/이체/가입금액 공통)로 금액 자릿수를 하나씩 누른다. */
export async function enterAmount(page: Page, digits: string) {
  for (const digit of digits) {
    await page.getByRole("button", { name: digit, exact: true }).click();
  }
}

/** 받는 계좌번호를 넣고 예금주 이름이 확인되면 다음 단계로 간다. */
export async function enterRecipient(page: Page, accountNumber: string, name: string) {
  await page.getByLabel("받는 계좌번호").fill(accountNumber);
  await expect(page.getByText(`예금주 ${name}`)).toBeVisible();
  await page.getByRole("button", { name: "다음" }).click();
  await expect(page.getByText("얼마를 보낼까요?")).toBeVisible();
}

/** 계좌개설 화면에서 계좌를 하나 만들고 홈으로 돌아가 계좌번호를 돌려준다. */
export async function openNewAccount(page: Page): Promise<string> {
  await page.goto("/accounts/open");
  await page.getByRole("button", { name: "계좌 개설하기" }).click();
  const text = await page.getByText(/계좌가 개설됐습니다/).textContent();
  const match = text?.match(/\d{3}-\d{6}-\d/);
  if (!match) throw new Error("opened account number not found");
  await page.getByRole("button", { name: "홈으로" }).click();
  return match[0];
}

/** 백엔드가 기본 DB가 아닌 곳에 붙어 있으면 E2E_DB_NAME으로 맞춘다. */
const DB_NAME = process.env.E2E_DB_NAME ?? "jbank";

/** 로컬 postgres 컨테이너에 SQL 하나를 실행하고 결과 한 칸을 돌려준다. */
export function queryLocalDb(sql: string): string {
  return execSync(`docker exec compose-postgres-1 psql -U jbank -d ${DB_NAME} -tAc "${sql}"`)
    .toString()
    .trim();
}

/** 로그인 화면으로는 다른 고객의 계좌번호를 알 방법이 없어 로컬 postgres 컨테이너를 직접 조회한다. */
export function accountNumberByLoginId(loginId: string): string {
  const sql = `SELECT a.account_number FROM accounts a JOIN customers c ON c.customer_id = a.customer_id WHERE c.login_id = '${loginId}' LIMIT 1;`;
  const out = queryLocalDb(sql);
  if (!out) throw new Error(`account not found for loginId=${loginId}`);
  return out;
}

/** 계좌해지 화면은 accountId로만 진입 가능한데 계좌개설 완료 화면은 accountNumber만 보여준다. */
export function accountIdByAccountNumber(accountNumber: string): string {
  const sql = `SELECT account_id FROM accounts WHERE account_number = '${accountNumber}' LIMIT 1;`;
  const out = queryLocalDb(sql);
  if (!out) throw new Error(`accountId not found for accountNumber=${accountNumber}`);
  return out;
}

/**
 * 환경변수 JBANK_OPERATOR_LOGIN_ID·PASSWORD로 만든 최초 관리자. 백엔드를 띄울 때와 같은 값을 준다.
 * 다른 운영자는 시험이 매번 새 이름으로 추가한다.
 */
export const FIRST_ADMIN = {
  loginId: process.env.JBANK_OPERATOR_LOGIN_ID ?? "e2e-admin",
  password: process.env.JBANK_OPERATOR_PASSWORD ?? "e2e-admin-password-1234",
};

export async function adminLogin(page: Page, loginId: string, password: string) {
  await page.goto("/admin/login");
  await page.getByLabel("운영자 아이디").fill(loginId);
  await page.getByLabel("비밀번호").fill(password);
  await page.getByRole("button", { name: "로그인", exact: true }).click();
  await expect(page.getByText(`${loginId} ·`)).toBeVisible();
}

/**
 * 운영과 같이 api 이미지를 일회성 컨테이너로 띄워 배치 하나를 끝까지 돌린다. 다른 DB나 이미지를 쓰려면
 * docker compose의 COMPOSE_FILE로 덮어쓸 파일을 더한다.
 */
export function runBatch(jobName: string, ...parameters: string[]) {
  execFileSync(
    "docker",
    [
      "compose", "--profile", "core", "--profile", "api", "run", "--rm", "--no-deps", "api",
      "java", "-jar", "/app/app.jar",
      "--spring.profiles.active=dev,batch", `--spring.batch.job.name=${jobName}`, ...parameters,
    ],
    {
      cwd: "../../infra/compose",
      env: { COMPOSE_FILE: "docker-compose.yml", ...process.env },
      stdio: "pipe",
    },
  );
}

const DAY_MS = 24 * 60 * 60 * 1000;

/** 어제의 KST 날짜. 오늘은 아직 마감할 수 없어 마감 시험은 어제를 마감한다. */
export const YESTERDAY = new Intl.DateTimeFormat("sv-SE", { timeZone: "Asia/Seoul" }).format(
  new Date(Date.now() - DAY_MS),
);

/**
 * 마감을 모두 지우고 기초잔액을 어제 23:50으로 옮긴다. 되풀이해도 늘 어제를 처음부터 마감할 수 있다. 잔액은 지금의
 * 기초잔액에서 두 시각 사이의 기록만큼 더하거나 빼서 구하므로, 그 사이에 회계 기록이 없던 때의 거래가 있으면 맞지 않는다.
 * 그런 DB에서는 새 DB로 시작한다.
 */
export function restartBooksYesterday() {
  const cutoff = `timestamptz '${YESTERDAY} 23:50:00+09'`;
  queryLocalDb(`
    SET client_min_messages = warning;
    CREATE TEMP TABLE new_opening AS
    SELECT b.account_code, coalesce(b.closing_balance, 0) + coalesce((
        SELECT sum(CASE WHEN (e.entry_type = 'DEBIT') = (b.account_code IN ('CASH', 'INTEREST_EXPENSE'))
                   THEN e.amount ELSE -e.amount END
                 * CASE WHEN e.occurred_at >= c.period_end THEN 1 ELSE -1 END)
        FROM accounting_entries e
        WHERE e.account_code = b.account_code
          AND e.occurred_at >= least(c.period_end, ${cutoff})
          AND e.occurred_at < greatest(c.period_end, ${cutoff})), 0) AS balance
    -- 기초잔액을 만든 뒤에 생긴 계정은 그 마감에 행이 없다. 0원으로 보고 함께 옮긴다.
    FROM (SELECT o.period_end, a.account_code, x.closing_balance
          FROM daily_closings o
          CROSS JOIN (SELECT account_code FROM daily_closing_balances
                      UNION SELECT account_code FROM accounting_entries) a
          LEFT JOIN daily_closing_balances x USING (closing_id, account_code)
          WHERE o.closing_type = 'OPENING') b
    CROSS JOIN LATERAL (SELECT b.period_end) c;
    TRUNCATE daily_closings CASCADE;
    WITH opening AS (
      INSERT INTO daily_closings (closing_type, closing_date, status, period_end, snapshot, finished_at)
      VALUES ('OPENING', '${YESTERDAY}', 'CLOSED', ${cutoff}, pg_current_snapshot(), now())
      RETURNING closing_id)
    INSERT INTO daily_closing_balances
      (closing_id, account_code, opening_balance, debit_total, credit_total, closing_balance)
    SELECT closing_id, account_code, 0, 0, 0, balance FROM opening, new_opening;
  `);
}

/** 고객 계좌의 거래를 어제 23:55에 한 것으로 옮기고, 오래된 순서로 거래번호를 돌려준다. */
export function moveTransactionsToYesterday(accountId: string): string[] {
  const at = `timestamptz '${YESTERDAY} 23:55:00+09'`;
  const mine = `(SELECT transaction_id FROM ledger_entries WHERE account_id = ${accountId})`;
  queryLocalDb(`
    UPDATE transactions SET processed_at = ${at} WHERE transaction_id IN ${mine};
    UPDATE gl_entries SET occurred_at = ${at} WHERE transaction_id IN ${mine};
    UPDATE ledger_entries SET occurred_at = ${at} WHERE account_id = ${accountId};
  `);
  return queryLocalDb(
    `SELECT transaction_id FROM ledger_entries WHERE account_id = ${accountId} ORDER BY entry_id`,
  ).split("\n");
}

/** 운영자가 손으로 돌리는 복구 SQL을 문서에 적힌 그대로 실행한다. */
export function runAccountingRepair() {
  execFileSync(
    "docker",
    ["exec", "-i", "compose-postgres-1", "psql", "-v", "ON_ERROR_STOP=1", "-U", "jbank", "-d", DB_NAME],
    { input: readFileSync("../../docs/runbook/accounting-repair.sql"), stdio: ["pipe", "pipe", "pipe"] },
  );
}
