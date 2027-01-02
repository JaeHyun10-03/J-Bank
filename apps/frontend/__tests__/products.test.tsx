import { screen, within } from "@testing-library/react";
import ProductDetailPage from "@/app/products/[productCode]/page";
import { apiClient } from "@/lib/api-client";
import { formatRate } from "@/lib/products";
import { ok, renderWithClient } from "@/lib/test-support";

jest.mock("next/navigation", () => ({
  useRouter: () => ({ push: jest.fn(), replace: jest.fn(), back: jest.fn() }),
  useParams: () => ({ productCode: "j-farm" }),
}));

const product = {
  productCode: "j-farm",
  productName: "J팜 농장",
  interestRate: "0.0300",
  minSubscriptionAmount: "10000.00",
  contractPeriodMonths: 12,
  interestTaxRate: "0.154",
  earlyTerminationRates: {
    firstMonthRate: "0.001000",
    tiers: [
      { fromPercent: 0, rate: "0.012000" },
      { fromPercent: 50, rate: "0.018000" },
      { fromPercent: 75, rate: "0.024000" },
    ],
  },
};

afterEach(() => jest.restoreAllMocks());

/** "이름: 값"으로 읽은 표의 줄. */
function rows(root: HTMLElement) {
  return Array.from(root.querySelectorAll("dl > div")).map(
    (row) => `${row.querySelector("dt")?.textContent}: ${row.querySelector("dd")?.textContent}`,
  );
}

it("상품 화면이 세금과 만기 전 해지 금리표를 서버가 준 값으로 보인다", async () => {
  jest.spyOn(apiClient, "get").mockResolvedValue(ok({ content: [product] }));
  renderWithClient(<ProductDetailPage />);

  const heading = await screen.findByRole("heading", { name: "만기 전에 해지하면" });
  expect(rows(heading.closest("section")!)).toEqual([
    "1개월 미만: 연 0.10%",
    "1개월 이상, 50% 미만: 연 1.20%",
    "가입 기간의 50% 이상, 75% 미만: 연 1.80%",
    "가입 기간의 75% 이상: 연 2.40%",
  ]);
  const tax = screen.getByText("이자에서 떼는 세금").closest("div")!;
  expect(within(tax).getByText("15.4%")).toBeTruthy();
});

it("서버의 표가 바뀌면 화면의 구간도 따라간다", async () => {
  const earlyTerminationRates = {
    firstMonthRate: "0.000500",
    tiers: [
      { fromPercent: 0, rate: "0.0128400" },
      { fromPercent: 60, rate: "0.0200000" },
    ],
  };
  jest
    .spyOn(apiClient, "get")
    .mockResolvedValue(
      ok({ content: [{ ...product, interestTaxRate: "0.1", earlyTerminationRates }] }),
    );
  renderWithClient(<ProductDetailPage />);

  const heading = await screen.findByRole("heading", { name: "만기 전에 해지하면" });
  expect(rows(heading.closest("section")!)).toEqual([
    "1개월 미만: 연 0.05%",
    "1개월 이상, 60% 미만: 연 1.284%",
    "가입 기간의 60% 이상: 연 2.00%",
  ]);
  expect(screen.getByText("10%")).toBeTruthy();
});

it.each([
  ["0.0350", "연 3.50%"],
  ["0.018000", "연 1.80%"],
  [null, "연 0.00%"],
])("%s은 %s로 보인다", (rate, text) => {
  expect(formatRate(rate)).toBe(text);
});
