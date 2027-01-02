"use client";

import { useParams } from "next/navigation";
import { useQuery } from "@tanstack/react-query";
import {
  Card,
  DataTable,
  Details,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { kst, won } from "@/lib/admin/format";
import {
  ACCOUNT_STATUS,
  CUSTOMER_STATUS,
  KYC_GRADE,
  label,
  RISK_LEVEL,
} from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { getData } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Customer = components["schemas"]["AdminCustomerDetail"];

/** 체험에는 서버가 주지 않는 값이다. "-"로 보이면 비어 있는 것과 구분되지 않는다. */
const HIDDEN = "체험에서는 볼 수 없어요";

export default function AdminCustomerPage() {
  const { customerId } = useParams<{ customerId: string }>();
  const { isDemo } = useOperator();
  const query = useQuery({
    queryKey: ["customer", customerId],
    queryFn: () => getData<Customer>(`/admin/customers/${encodeURIComponent(customerId)}`),
  });
  const customer = query.data;
  const secret = (value: string | undefined) => (isDemo ? HIDDEN : value);

  return (
    <>
      <PageTitle>고객 {customerId}</PageTitle>
      <QueryView query={query}>
        {customer ? (
          <>
            <Card title="기본 정보">
              <Details
                rows={[
                  ["이름", customer.name],
                  ["로그인ID", customer.loginId],
                  [
                    "상태",
                    <StatusBadge key="status" value={customer.status}>
                      {label(CUSTOMER_STATUS, customer.status)}
                    </StatusBadge>,
                  ],
                  [isDemo ? "출생 연도" : "생년월일", customer.birthDate],
                  ["전화번호", customer.phone],
                  ["주소", secret(customer.address)],
                  ["직업", secret(customer.occupation)],
                  ["고객확인 등급", label(KYC_GRADE, customer.kycGrade)],
                  ["자금세탁 위험", label(RISK_LEVEL, customer.amlRiskLevel)],
                  ["거래 목적", secret(customer.transactionPurpose)],
                  ["자금 출처", secret(customer.fundSource)],
                  ["가입일", kst(customer.createdAt)],
                ]}
              />
            </Card>
            <Card title="계좌">
              <DataTable
                caption="계좌 목록"
                rows={customer.accounts ?? []}
                rowKey={(row) => row.accountId!}
                empty="계좌가 없어요."
                columns={[
                  {
                    title: "계좌번호",
                    cell: (row) => (
                      <TextLink href={`/admin/accounts/${row.accountId}`}>{row.accountNumber}</TextLink>
                    ),
                  },
                  {
                    title: "상태",
                    cell: (row) => (
                      <StatusBadge value={row.status}>{label(ACCOUNT_STATUS, row.status)}</StatusBadge>
                    ),
                  },
                  { title: "잔액", number: true, cell: (row) => won(row.balance) },
                  { title: "개설일", cell: (row) => kst(row.openedAt) },
                ]}
              />
            </Card>
            <Card title="등급 이력">
              <DataTable
                caption="고객확인 등급 이력"
                rows={customer.gradeHistory ?? []}
                rowKey={(row) => `${row.assessedAt}-${row.kycGrade}`}
                empty="등급이 바뀐 적이 없어요."
                columns={[
                  { title: "평가 시각", cell: (row) => kst(row.assessedAt) },
                  { title: "등급", cell: (row) => label(KYC_GRADE, row.kycGrade) },
                  { title: "위험", cell: (row) => label(RISK_LEVEL, row.amlRiskLevel) },
                  { title: "거래 목적", cell: (row) => secret(row.transactionPurpose) ?? "-" },
                  { title: "자금 출처", cell: (row) => secret(row.fundSource) ?? "-" },
                ]}
              />
            </Card>
          </>
        ) : null}
      </QueryView>
    </>
  );
}
