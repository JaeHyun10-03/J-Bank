package com.jbank.batch.interest;

import com.jbank.global.exception.ErrorCode;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.ContractTerms;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.domain.ProductException;
import com.jbank.product.repository.ProductRepository;
import java.math.RoundingMode;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MaturedContractInterestItemProcessor
    implements ItemProcessor<ProductContract, MaturedContractInterest> {

  private final ProductRepository productRepository;
  private final RoundingMode roundingMode;

  public MaturedContractInterestItemProcessor(
      ProductRepository productRepository,
      @Value("${jbank.batch.interest.rounding-mode:DOWN}") String roundingMode) {
    this.productRepository = productRepository;
    this.roundingMode = RoundingMode.valueOf(roundingMode);
  }

  @Override
  public MaturedContractInterest process(ProductContract contract) {
    if (contract.getStatus() != ContractStatus.ACTIVE) {
      return null;
    }
    // 이전 버전이 넣은 계약에는 조건이 없다. 그때만 지급할 때의 상품 조건을 쓴다.
    ContractTerms terms =
        contract
            .getTerms()
            .or(
                () ->
                    productRepository
                        .findByProductCode(contract.getProductCode())
                        .map(ContractTerms::of))
            .orElseThrow(() -> new ProductException(ErrorCode.COMMON_004_NOT_FOUND));
    return new MaturedContractInterest(
        contract,
        InterestCalculator.calculate(
            contract.getSubscriptionAmount(),
            terms.interestRate(),
            terms.contractPeriodMonths(),
            roundingMode));
  }
}
