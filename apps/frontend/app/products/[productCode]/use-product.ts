"use client";

import { useEffect } from "react";
import { useParams, useRouter } from "next/navigation";
import { useProducts } from "@/lib/products";

/** 주소의 상품. 서버가 팔지 않는 상품(없앤 대출·카드 주소 포함)이면 상품 목록으로 보낸다. */
export function useProduct() {
  const { productCode } = useParams<{ productCode: string }>();
  const router = useRouter();
  const productsQuery = useProducts();
  const product = productsQuery.data?.find((p) => p.productCode === productCode);
  const unknown = productsQuery.isSuccess && !product;

  useEffect(() => {
    if (unknown) router.replace("/products");
  }, [unknown, router]);

  return { productCode, product, isError: productsQuery.isError };
}
