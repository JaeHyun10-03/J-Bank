package com.jbank.product.service;

import com.jbank.global.exception.ErrorCode;
import com.jbank.product.domain.ContractTerms;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.domain.ProductException;
import com.jbank.product.repository.ProductRepository;
import org.springframework.stereotype.Component;

/** 지급할 금액을 계산할 때 쓸 가입 조건. 계약에 고정된 조건을 쓰고, 이전 버전이 조건 없이 넣은 계약만 지금의 상품 조건을 쓴다. */
@Component
public class ContractTermsReader {

  private final ProductRepository productRepository;

  public ContractTermsReader(ProductRepository productRepository) {
    this.productRepository = productRepository;
  }

  public ContractTerms termsOf(ProductContract contract) {
    return contract
        .getTerms()
        .or(
            () ->
                productRepository
                    .findByProductCode(contract.getProductCode())
                    .map(ContractTerms::of))
        .orElseThrow(() -> new ProductException(ErrorCode.COMMON_004_NOT_FOUND));
  }
}
