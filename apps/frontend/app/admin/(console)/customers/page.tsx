"use client";

import { useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import {
  AdminButton,
  Card,
  COMPACT,
  DataTable,
  PageTitle,
  QueryView,
  StatusBadge,
  TextLink,
} from "@/components/admin/parts";
import { SelectField, TextField } from "@/components/text-field";
import { adminClient } from "@/lib/admin/client";
import { kst } from "@/lib/admin/format";
import { CUSTOMER_STATUS, KYC_GRADE, label } from "@/lib/admin/labels";
import { useOperator } from "@/lib/admin/operator";
import { useCursorList } from "@/lib/admin/queries";
import type { components } from "@/types/api";

type Customer = components["schemas"]["AdminCustomerSummary"];
type Page = components["schemas"]["CursorPageAdminCustomerSummary"];
type SearchType = NonNullable<components["schemas"]["AdminCustomerSearchRequest"]["searchType"]>;
type Search = { searchType: SearchType; keyword: string };

const SEARCH_TYPES: [SearchType, string][] = [
  ["NAME", "이름(앞부분)"],
  ["LOGIN_ID", "로그인ID"],
  ["ACCOUNT_NUMBER", "계좌번호"],
  ["CUSTOMER_ID", "고객번호"],
];

/** 상세를 보고 돌아와도 검색이 남게 조회 저장소에 둔다. 주소나 브라우저 저장소에는 남기지 않는다. */
const LAST_SEARCH = ["last-customer-search"];
const ALL: Search = { searchType: "NAME", keyword: "" };

export default function AdminCustomersPage() {
  const { isDemo } = useOperator();
  const queryClient = useQueryClient();
  const [search, setSearch] = useState<Search>(
    () => queryClient.getQueryData<Search>(LAST_SEARCH) ?? ALL,
  );
  const [draft, setDraft] = useState(search);
  const [error, setError] = useState<string | null>(null);

  const list = useCursorList<Customer>(["customers", search], async (cursor) => {
    const response = await adminClient.post<{ data: Page }>("/admin/customers/search", {
      ...(search.keyword ? search : {}),
      cursor,
    });
    return response.data.data;
  });

  function submit(next: Search) {
    const keyword = next.keyword.trim();
    if (next.searchType === "NAME" && keyword.length === 1) {
      setError("이름은 두 글자부터 찾을 수 있어요.");
      return;
    }
    if (next.searchType === "CUSTOMER_ID" && keyword && !/^\d{1,18}$/.test(keyword)) {
      setError("고객번호는 숫자로 입력해주세요.");
      return;
    }
    setError(null);
    const trimmed = { ...next, keyword };
    setDraft(trimmed);
    setSearch(trimmed);
    queryClient.setQueryData(LAST_SEARCH, trimmed);
  }

  return (
    <>
      <PageTitle
        description={
          isDemo ? "체험에서는 최근 가입순 목록만 볼 수 있어요." : "조회한 내용은 감사로그에 남아요."
        }
      >
        고객·계좌
      </PageTitle>
      {isDemo ? null : (
        <Card>
          <form
            noValidate
            className="grid grid-cols-1 items-start gap-[12px] sm:grid-cols-[180px_1fr]"
            onSubmit={(e) => {
              e.preventDefault();
              submit(draft);
            }}
          >
            <SelectField
              label="찾을 항목"
              className={COMPACT}
              value={draft.searchType}
              onChange={(e) => setDraft({ ...draft, searchType: e.target.value as SearchType })}
            >
              {SEARCH_TYPES.map(([value, name]) => (
                <option key={value} value={value}>
                  {name}
                </option>
              ))}
            </SelectField>
            <TextField
              label="검색어"
              className={COMPACT}
              maxLength={100}
              autoComplete="off"
              value={draft.keyword}
              error={error}
              onChange={(e) => setDraft({ ...draft, keyword: e.target.value })}
            />
            <div className="flex flex-wrap gap-[8px] sm:col-span-2">
              <AdminButton type="submit" variant="primary">
                검색
              </AdminButton>
              <AdminButton onClick={() => submit(ALL)}>전체 보기</AdminButton>
            </div>
          </form>
        </Card>
      )}
      <Card title={search.keyword ? "검색 결과" : "최근 가입한 고객"}>
        <QueryView query={list}>
          {list.data ? (
            <DataTable
              caption="고객 목록"
              rows={list.rows}
              rowKey={(row) => row.customerId!}
              empty="조건에 맞는 고객이 없어요."
              columns={[
                {
                  title: "고객번호",
                  cell: (row) => (
                    <TextLink href={`/admin/customers/${row.customerId}`}>{row.customerId}</TextLink>
                  ),
                },
                { title: "이름", cell: (row) => row.name },
                { title: "로그인ID", cell: (row) => row.loginId ?? "-" },
                {
                  title: "상태",
                  cell: (row) => (
                    <StatusBadge value={row.status}>{label(CUSTOMER_STATUS, row.status)}</StatusBadge>
                  ),
                },
                { title: "고객확인 등급", cell: (row) => label(KYC_GRADE, row.kycGrade) },
                { title: "가입일", cell: (row) => kst(row.createdAt) },
              ]}
            />
          ) : null}
        </QueryView>
      </Card>
    </>
  );
}
